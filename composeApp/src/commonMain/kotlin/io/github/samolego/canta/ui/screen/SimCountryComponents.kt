@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.samolego.canta.ui.screen

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.samolego.canta.core.sim.SimCardInfo
import io.github.samolego.canta.data.sim.CountryPresets
import io.github.samolego.canta.data.sim.PresetCarriers
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.sim_carrier
import io.github.samolego.canta.generated.resources.sim_country
import io.github.samolego.canta.generated.resources.sim_custom
import io.github.samolego.canta.generated.resources.sim_overview_country
import io.github.samolego.canta.generated.resources.sim_custom_carrier
import io.github.samolego.canta.generated.resources.sim_custom_country
import io.github.samolego.canta.generated.resources.sim_overview_default
import io.github.samolego.canta.generated.resources.sim_overview_no_override
import io.github.samolego.canta.generated.resources.sim_overview_override
import io.github.samolego.canta.generated.resources.sim_overview_carrier
import io.github.samolego.canta.generated.resources.sim_overview_title
import io.github.samolego.canta.generated.resources.sim_picker_hint
import io.github.samolego.canta.generated.resources.sim_slot_value
import io.github.samolego.canta.generated.resources.sim_title
import io.github.samolego.canta.generated.resources.sim_refresh
import io.github.samolego.canta.generated.resources.sim_select_card
import io.github.samolego.canta.generated.resources.sim_select_country
import io.github.samolego.canta.generated.resources.sim_select_carrier
import io.github.samolego.canta.generated.resources.sim_loading
import org.jetbrains.compose.resources.stringResource

private val SimCardShape = RoundedCornerShape(24.dp)
private val SimPillShape = CircleShape
private val SimSelectShape = RoundedCornerShape(20.dp)

@Composable
internal fun NrfrHeader(onBack: () -> Unit, onRefresh: () -> Unit, enabled: Boolean) {
    ScreenTopBar(
        onNavigateBack = onBack,
        title = stringResource(Res.string.sim_title),
        actions = {
            TextButton(onClick = onRefresh, enabled = enabled) {
                Text(stringResource(Res.string.sim_refresh), color = MaterialTheme.colorScheme.primary)
            }
        },
    )
}

@Composable
internal fun SectionLabel(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, top = 4.dp),
    )
}

@Composable
internal fun CurrentConfigsOverview(simCards: List<SimCardInfo>, isLoading: Boolean, errorMessage: String?) {
    Surface(
        modifier = Modifier.fillMaxWidth(), shape = SimCardShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(bottom = 8.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(Res.string.sim_overview_title), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (isLoading) StatusBusySpinner(MaterialTheme.colorScheme.primary)
            }
            when {
                errorMessage != null && simCards.isEmpty() -> Text(errorMessage, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.error)
                simCards.isEmpty() && isLoading -> Text(stringResource(Res.string.sim_loading), Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                simCards.isEmpty() -> Text(stringResource(Res.string.sim_overview_no_override), Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                else -> simCards.sortedBy { it.slot }.forEach { SimConfigSummary(it) }
            }
        }
    }
}

@Composable
private fun SimConfigSummary(sim: SimCardInfo) {
    val country = sim.currentConfig["国家码"]
    val carrier = sim.currentConfig["运营商名称"]
    val hasOverride = country != null || carrier != null
    val summary = listOfNotNull(
        country?.let { stringResource(Res.string.sim_overview_country, it) },
        carrier?.let { stringResource(Res.string.sim_overview_carrier, it) },
    ).joinToString(" · ").ifBlank { stringResource(Res.string.sim_overview_no_override) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp).clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("SIM${sim.slot}", Modifier.clip(SimPillShape).background(MaterialTheme.colorScheme.onSurface).padding(horizontal = 10.dp, vertical = 8.dp), style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.surface)
        Column(Modifier.weight(1f)) {
            Text(sim.carrierName.ifBlank { "SIM ${sim.slot}" }, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(summary, style = MaterialTheme.typography.bodySmall.copy(fontFamily = if (hasOverride) FontFamily.Monospace else FontFamily.SansSerif), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Text(stringResource(if (hasOverride) Res.string.sim_overview_override else Res.string.sim_overview_default), Modifier.clip(SimPillShape).background(MaterialTheme.colorScheme.surface).padding(horizontal = 10.dp, vertical = 6.dp), style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun StatusBusySpinner(color: Color) {
    val spin = rememberInfiniteTransition(label = "sim-status-busy")
    val angle by spin.animateFloat(0f, 360f, infiniteRepeatable(tween(800, easing = LinearEasing)), label = "sim-status-angle")
    Canvas(Modifier.size(16.dp)) { drawArc(color, angle, 270f, false, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round)) }
}

@Composable
internal fun SimCardSelector(simCards: List<SimCardInfo>, selectedSimCard: SimCardInfo?, isExpanded: Boolean, onExpandedChange: (Boolean) -> Unit, onSimCardSelected: (SimCardInfo) -> Unit) {
    val sheetState = rememberModalBottomSheetState()
    SelectField("SIM 卡", selectedSimCard?.let { stringResource(Res.string.sim_slot_value, it.slot, it.carrierName) } ?: "", isExpanded, "SIM") { onExpandedChange(true) }
    if (isExpanded) ModalBottomSheet(onDismissRequest = { onExpandedChange(false) }, sheetState = sheetState, containerColor = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)) {
        SheetTitle(stringResource(Res.string.sim_select_card))
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp).padding(horizontal = 8.dp)) {
            items(simCards) { sim -> SelectorSheetOption(stringResource(Res.string.sim_slot_value, sim.slot, sim.carrierName), formatConfigSummary(sim), selectedSimCard?.subId == sim.subId) { onSimCardSelected(sim); onExpandedChange(false) } }
        }
        Spacer(Modifier.height(20.dp))
    }
}

private fun formatConfigSummary(sim: SimCardInfo): String = if (sim.currentConfig.isEmpty()) "无覆盖配置" else sim.currentConfig.entries.joinToString(" · ") { (k, v) -> "$k: $v" }

@Composable
internal fun CountryCodeSelector(selectedCountryCode: String, isCustomCountryCode: Boolean, customCountryCode: String, isExpanded: Boolean, onExpandedChange: (Boolean) -> Unit, onCountryCodeSelected: (String) -> Unit, onCustomSelected: () -> Unit) {
    val sheetState = rememberModalBottomSheetState()
    val display = when {
        isCustomCountryCode -> stringResource(Res.string.sim_custom)
        selectedCountryCode.isEmpty() -> ""
        else -> CountryPresets.countries.firstOrNull { it.code.equals(selectedCountryCode, true) }?.let { "${it.name} (${it.code})" } ?: selectedCountryCode
    }
    SelectField(stringResource(Res.string.sim_country), display, isExpanded, "CN") { onExpandedChange(true) }
    if (isExpanded) ModalBottomSheet(onDismissRequest = { onExpandedChange(false) }, sheetState = sheetState, containerColor = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)) {
        SheetTitle(stringResource(Res.string.sim_select_country))
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp).padding(horizontal = 8.dp)) {
            items(CountryPresets.countries) { country -> SelectorSheetOption("${country.name} (${country.code})", selected = !isCustomCountryCode && selectedCountryCode == country.code) { onCountryCodeSelected(country.code); onExpandedChange(false) } }
            item { HorizontalDivider(Modifier.padding(vertical = 4.dp)); SelectorSheetOption(stringResource(Res.string.sim_custom), selected = isCustomCountryCode) { onCustomSelected(); onExpandedChange(false) } }
        }
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
internal fun CustomCountryCodeInput(value: String, onValueChange: (String) -> Unit) {
    val focus = LocalFocusManager.current
    OutlinedTextField(value, onValueChange, label = { Text(stringResource(Res.string.sim_custom_country)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }), singleLine = true, shape = SimSelectShape, modifier = Modifier.fillMaxWidth())
}

private data class CarrierMenuRow(val carrier: PresetCarriers.CarrierPreset? = null, val title: String? = null)

@Composable
internal fun CarrierSelector(selectedCarrier: PresetCarriers.CarrierPreset?, selectedCountryCode: String, isCustomCountryCode: Boolean, isExpanded: Boolean, onExpandedChange: (Boolean) -> Unit, onCarrierSelected: (PresetCarriers.CarrierPreset) -> Unit) {
    val sheetState = rememberModalBottomSheetState()
    val carriersByRegion = remember(selectedCountryCode, isCustomCountryCode) {
        val byRegion: Map<String, List<PresetCarriers.CarrierPreset>> =
            PresetCarriers.presets.filter { it.region.isNotEmpty() }.groupBy { it.region }
        val regions: List<String> = if (!isCustomCountryCode && selectedCountryCode.length == 2 && byRegion.containsKey(selectedCountryCode.uppercase())) {
            listOf(selectedCountryCode.uppercase())
        } else {
            CountryPresets.countries.map { it.code }
        }
        buildList<CarrierMenuRow> {
            regions.forEach { code ->
                byRegion[code]?.let { list ->
                    add(CarrierMenuRow(title = CountryPresets.countries.firstOrNull { it.code == code }?.name ?: code))
                    list.sortedBy { it.name }.forEach { add(CarrierMenuRow(carrier = it)) }
                }
            }
            PresetCarriers.presets.filter { it.region.isEmpty() }.forEach { add(CarrierMenuRow(carrier = it)) }
        }
    }
    SelectField(stringResource(Res.string.sim_carrier), selectedCarrier?.name.orEmpty(), isExpanded, "OP") { onExpandedChange(true) }
    if (isExpanded) ModalBottomSheet(onDismissRequest = { onExpandedChange(false) }, sheetState = sheetState, containerColor = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)) {
        SheetTitle(stringResource(Res.string.sim_select_carrier))
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 520.dp).padding(horizontal = 8.dp)) {
            items(carriersByRegion) { entry ->
                val carrier = entry.carrier
                if (carrier == null) {
                    Text(entry.title.orEmpty(), Modifier.padding(horizontal = 16.dp, vertical = 10.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    SelectorSheetOption(carrier.name, selected = selectedCarrier == carrier) { onCarrierSelected(carrier); onExpandedChange(false) }
                }
            }
        }
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
internal fun CustomCarrierNameInput(value: String, onValueChange: (String) -> Unit) {
    OutlinedTextField(value, onValueChange, label = { Text(stringResource(Res.string.sim_custom_carrier)) }, singleLine = true, shape = SimSelectShape, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun SelectField(label: String, value: String, expanded: Boolean, iconGlyph: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(SimSelectShape).background(MaterialTheme.colorScheme.surfaceContainerLow).border(if (expanded) 1.5.dp else 1.dp, if (expanded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, SimSelectShape).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) { Text(iconGlyph, style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.primary) }
        Column(Modifier.weight(1f)) { Text(label, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.height(2.dp)); Text(value.ifEmpty { stringResource(Res.string.sim_picker_hint) }, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold), color = if (value.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        Icon(Icons.Default.KeyboardArrowDown, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SheetTitle(title: String) { Text(title, Modifier.padding(horizontal = 24.dp, vertical = 10.dp), style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)) }

@Composable
private fun SelectorSheetOption(text: String, supportingText: String? = null, selected: Boolean = false, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(text, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold), color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (!supportingText.isNullOrBlank()) Text(supportingText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun SoftStatusBanner(message: String?, isError: Boolean, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    AnimatedVisibility(!message.isNullOrBlank(), modifier, enter = fadeIn() + slideInVertically { it / 3 }, exit = fadeOut() + slideOutVertically { it / 3 }) {
        val color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
        Surface(Modifier.clickable(onClick = onDismiss), shape = SimPillShape, color = if (isError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer, shadowElevation = 4.dp, border = BorderStroke(1.dp, color.copy(alpha = .18f))) {
            Row(Modifier.padding(horizontal = 18.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(color)); Text(message.orEmpty(), style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold), color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
internal fun ActionButtons(effectiveSimCard: SimCardInfo?, selectedCountryCode: String, selectedCarrierName: String?, isApplyingConfig: Boolean, activeAction: String?, onReset: (SimCardInfo) -> Unit, onSave: (SimCardInfo) -> Unit) {
    Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(onClick = { effectiveSimCard?.let(onReset) }, modifier = Modifier.weight(1f).height(44.dp), enabled = !isApplyingConfig && effectiveSimCard != null, shape = SimPillShape) { Text(if (isApplyingConfig && activeAction == "reset") "还原中…" else "还原配置") }
        Button(onClick = { effectiveSimCard?.let(onSave) }, modifier = Modifier.weight(1f).height(44.dp), enabled = !isApplyingConfig && effectiveSimCard != null && (selectedCountryCode.isNotEmpty() || !selectedCarrierName.isNullOrBlank()), shape = SimPillShape) { Text(if (isApplyingConfig && activeAction == "save") "保存中…" else "保存配置") }
    }
}
