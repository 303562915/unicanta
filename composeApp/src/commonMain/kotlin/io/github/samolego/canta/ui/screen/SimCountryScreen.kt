package io.github.samolego.canta.ui.screen

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.samolego.canta.core.sim.SimCarrierConfig
import io.github.samolego.canta.core.sim.SimCardInfo
import io.github.samolego.canta.core.sim.SimSlots
import io.github.samolego.canta.core.sim.SimBlock
import io.github.samolego.canta.core.sim.SimWrite
import io.github.samolego.canta.data.sim.CountryPresets
import io.github.samolego.canta.data.sim.PresetCarriers
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.app_icon
import io.github.samolego.canta.generated.resources.sim_carrier
import io.github.samolego.canta.generated.resources.sim_carrier_unset
import io.github.samolego.canta.generated.resources.sim_country
import io.github.samolego.canta.generated.resources.sim_country_unset
import io.github.samolego.canta.generated.resources.sim_custom
import io.github.samolego.canta.generated.resources.sim_custom_carrier
import io.github.samolego.canta.generated.resources.sim_custom_country
import io.github.samolego.canta.generated.resources.sim_failed
import io.github.samolego.canta.generated.resources.sim_intro
import io.github.samolego.canta.generated.resources.sim_overview_carrier
import io.github.samolego.canta.generated.resources.sim_overview_country
import io.github.samolego.canta.generated.resources.sim_overview_default
import io.github.samolego.canta.generated.resources.sim_overview_no_override
import io.github.samolego.canta.generated.resources.sim_overview_override
import io.github.samolego.canta.generated.resources.sim_overview_title
import io.github.samolego.canta.generated.resources.sim_picker_hint
import io.github.samolego.canta.generated.resources.sim_refresh
import io.github.samolego.canta.generated.resources.sim_reset
import io.github.samolego.canta.generated.resources.sim_reset_done
import io.github.samolego.canta.generated.resources.sim_save
import io.github.samolego.canta.generated.resources.sim_saved
import io.github.samolego.canta.generated.resources.sim_working
import io.github.samolego.canta.generated.resources.sim_read_failed
import io.github.samolego.canta.generated.resources.sim_section_target
import io.github.samolego.canta.generated.resources.sim_section_override
import io.github.samolego.canta.generated.resources.sim_check_shizuku
import io.github.samolego.canta.generated.resources.sim_no_available_card
import io.github.samolego.canta.generated.resources.sim_reset_confirm
import io.github.samolego.canta.generated.resources.common_cancel
import io.github.samolego.canta.generated.resources.common_confirm
import io.github.samolego.canta.ui.fl.FlBarButton
import io.github.samolego.canta.ui.fl.FlGlyphs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private data class SlotFormDraft(
    val countryCode: String,
    val customCountryCode: String,
    val isCustomCountryCode: Boolean,
    val carrier: PresetCarriers.CarrierPreset?,
    val customCarrierName: String,
)

private fun draftFromSimConfig(sim: SimCardInfo): SlotFormDraft {
    val countryCode = sim.currentConfig["国家码"]?.trim()?.uppercase().orEmpty()
    val carrierName = sim.currentConfig["运营商名称"]?.trim().orEmpty()
    if (countryCode.isEmpty() && carrierName.isEmpty()) return SlotFormDraft("", "", false, null, "")
    val knownCountry = CountryPresets.countries.any { it.code.equals(countryCode, ignoreCase = true) }
    val matched = PresetCarriers.presets.firstOrNull { it.name != "自定义" && (it.name == carrierName || it.displayName == carrierName) }
    val customPreset = PresetCarriers.presets.firstOrNull { it.name == "自定义" }
    return SlotFormDraft(countryCode, if (countryCode.isNotEmpty() && !knownCountry) countryCode else "", countryCode.isNotEmpty() && !knownCountry, matched ?: if (carrierName.isNotEmpty()) customPreset else null, matched?.displayName ?: carrierName)
}

private object SimOperationState {
    private var running = false
    @Synchronized fun begin(): Boolean { if (running) return false; running = true; return true }
    @Synchronized fun end() { running = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SimCountryScreen(onNavigateBack: () -> Unit) {
    val appContext = LocalContext.current.applicationContext
    val coroutineScope = rememberCoroutineScope()
    var selectedSlot by rememberSaveable { mutableStateOf<Int?>(null) }
    var selectedSimCard by remember { mutableStateOf<SimCardInfo?>(null) }
    var selectedCountryCode by remember { mutableStateOf("") }
    var customCountryCode by remember { mutableStateOf("") }
    var isCustomCountryCode by remember { mutableStateOf(false) }
    var selectedCarrier by remember { mutableStateOf<PresetCarriers.CarrierPreset?>(null) }
    var customCarrierName by remember { mutableStateOf("") }
    var simCards by remember { mutableStateOf<List<SimCardInfo>>(emptyList()) }
    var isLoadingSimCards by remember { mutableStateOf(false) }
    var simCardsError by remember { mutableStateOf<String?>(null) }
    var isSimCardMenuExpanded by remember { mutableStateOf(false) }
    var isCountryCodeMenuExpanded by remember { mutableStateOf(false) }
    var isCarrierMenuExpanded by remember { mutableStateOf(false) }
    var isApplyingConfig by remember { mutableStateOf(false) }
    var activeAction by remember { mutableStateOf<String?>(null) }
    var refreshTrigger by remember { mutableIntStateOf(0) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var statusIsError by remember { mutableStateOf(false) }
    var resetTarget by remember { mutableStateOf<SimCardInfo?>(null) }
    val slotDrafts = remember { mutableStateMapOf<Int, SlotFormDraft>() }
    val savedMessage = stringResource(Res.string.sim_saved)
    val resetMessage = stringResource(Res.string.sim_reset_done)
    val noRuntimeText = stringResource(Res.string.sim_check_shizuku)
    val noSimText = stringResource(Res.string.sim_no_available_card)
    val readFailedText = stringResource(Res.string.sim_read_failed)
    fun currentDraft() = SlotFormDraft(selectedCountryCode, customCountryCode, isCustomCountryCode, selectedCarrier, customCarrierName)
    fun applyDraft(draft: SlotFormDraft) {
        selectedCountryCode = draft.countryCode; customCountryCode = draft.customCountryCode; isCustomCountryCode = draft.isCustomCountryCode
        selectedCarrier = draft.carrier; customCarrierName = draft.customCarrierName
        isCountryCodeMenuExpanded = false; isCarrierMenuExpanded = false
    }
    fun switchToSim(next: SimCardInfo) {
        selectedSimCard?.takeIf { it.slot != next.slot }?.let { slotDrafts[it.slot] = currentDraft() }
        selectedSlot = next.slot; selectedSimCard = next; applyDraft(slotDrafts[next.slot] ?: draftFromSimConfig(next))
    }
    fun refreshSimCards() { refreshTrigger++ }

    LaunchedEffect(statusMessage) {
        val message = statusMessage ?: return@LaunchedEffect
        kotlinx.coroutines.delay(2800)
        if (statusMessage == message) statusMessage = null
    }
    LaunchedEffect(appContext, refreshTrigger) {
        isLoadingSimCards = true; simCardsError = null
        runCatching { withContext(Dispatchers.IO) { SimCarrierConfig.slots() } }
            .onSuccess { result -> when (result) {
                is SimSlots.Loaded -> { simCards = result.slots; if (result.slots.isEmpty()) simCardsError = noRuntimeText }
                is SimSlots.Blocked -> { simCards = emptyList(); simCardsError = when (result.reason) {
                    SimBlock.NO_RUNTIME, SimBlock.NO_PERMISSION -> noRuntimeText
                    SimBlock.NO_SIM -> noSimText
                    SimBlock.READ_FAILED -> readFailedText
                } }
            } }.onFailure { simCardsError = it.message ?: readFailedText }
        isLoadingSimCards = false
    }
    LaunchedEffect(simCards, selectedSlot) {
        if (simCards.isEmpty()) { selectedSimCard = null; return@LaunchedEffect }
        val slot = selectedSlot ?: simCards.minByOrNull { it.slot }?.slot
        if (selectedSlot == null && slot != null) selectedSlot = slot
        val next = simCards.find { it.slot == slot } ?: simCards.first()
        if (selectedSimCard?.slot != next.slot) switchToSim(next) else selectedSimCard = next
    }
    fun saveSim(sim: SimCardInfo) {
        if (!isApplyingConfig && SimOperationState.begin()) {
            val carrierName = if (selectedCarrier?.name == "自定义") customCarrierName.takeIf(String::isNotEmpty) else selectedCarrier?.displayName
            val countryCode = if (isCustomCountryCode) customCountryCode.takeIf { it.length == 2 } else selectedCountryCode
            coroutineScope.launch {
                isApplyingConfig = true; activeAction = "save"
                try { when (val result = withContext(Dispatchers.IO) { SimCarrierConfig.apply(sim.subId, countryCode, carrierName) }) {
                    SimWrite.Ok -> { statusIsError = false; statusMessage = savedMessage; slotDrafts[sim.slot] = currentDraft(); refreshSimCards() }
                    is SimWrite.Refused -> error(result.message)
                } } catch (e: Exception) { statusIsError = true; statusMessage = stringResource(Res.string.sim_failed, e.message ?: e.toString()) }
                finally { SimOperationState.end(); isApplyingConfig = false; activeAction = null }
            }
        }
    }
    fun resetSim(sim: SimCardInfo) {
        if (!isApplyingConfig && SimOperationState.begin()) coroutineScope.launch {
            isApplyingConfig = true; activeAction = "reset"
            try { when (val result = withContext(Dispatchers.IO) { SimCarrierConfig.reset(sim.subId) }) {
                SimWrite.Ok -> { statusIsError = false; statusMessage = resetMessage; refreshSimCards(); slotDrafts.remove(sim.slot); selectedCountryCode = ""; customCountryCode = ""; isCustomCountryCode = false; selectedCarrier = null; customCarrierName = "" }
                is SimWrite.Refused -> error(result.message)
            } } catch (e: Exception) { statusIsError = true; statusMessage = stringResource(Res.string.sim_failed, e.message ?: e.toString()) }
            finally { SimOperationState.end(); isApplyingConfig = false; activeAction = null }
        }
    }
    fun requestAccess() { coroutineScope.launch { SimCarrierConfig.requestAccess(); refreshSimCards() } }

    val effectiveSim = selectedSimCard ?: simCards.firstOrNull()
    Scaffold(Modifier.fillMaxSize(), containerColor = MaterialTheme.colorScheme.background) { innerPadding ->
        Box(Modifier.fillMaxSize().padding(innerPadding).statusBarsPadding()) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 88.dp)) {
                NrfrHeader(onNavigateBack, { refreshSimCards() }, null)
                Text(stringResource(Res.string.sim_intro), Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 18.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CurrentConfigsOverview(simCards, isLoadingSimCards, simCardsError)
                    SectionLabel(stringResource(Res.string.sim_section_target))
                    SimCardSelector(simCards, effectiveSim, isSimCardMenuExpanded, { isSimCardMenuExpanded = it }, ::switchToSim)
                    SectionLabel(stringResource(Res.string.sim_section_override))
                    CountryCodeSelector(selectedCountryCode, isCustomCountryCode, customCountryCode, isCountryCodeMenuExpanded, { isCountryCodeMenuExpanded = it }, { code -> selectedCountryCode = code; isCustomCountryCode = false; if (selectedCarrier?.region != code) { selectedCarrier = null; customCarrierName = "" } }, { isCustomCountryCode = true; selectedCountryCode = customCountryCode })
                    if (isCustomCountryCode) CustomCountryCodeInput(customCountryCode) { customCountryCode = it; selectedCountryCode = it }
                    CarrierSelector(selectedCarrier, selectedCountryCode, isCustomCountryCode, isCarrierMenuExpanded, { isCarrierMenuExpanded = it }) { preset -> selectedCarrier = preset; customCarrierName = preset.displayName; if (preset.region.length == 2) { selectedCountryCode = preset.region; isCustomCountryCode = false } }
                    if (selectedCarrier?.name == "自定义") CustomCarrierNameInput(customCarrierName) { customCarrierName = it }
                    Spacer(Modifier.height(16.dp))
                }
            }
            SoftStatusBanner(statusMessage, statusIsError, { statusMessage = null }, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(horizontal = 24.dp).padding(bottom = 72.dp))
            ActionButtons(effectiveSim, selectedCountryCode, if (selectedCarrier?.name == "自定义") customCarrierName else selectedCarrier?.displayName, isApplyingConfig, activeAction, { resetTarget = it }, ::saveSim)
        }
    }
    resetTarget?.let { sim ->
        AlertDialog(
            onDismissRequest = { resetTarget = null },
            title = { Text(stringResource(Res.string.sim_reset)) },
            text = { Text(stringResource(Res.string.sim_reset_confirm, sim.slot)) },
            confirmButton = {
                TextButton(onClick = { resetTarget = null; resetSim(sim) }) {
                    Text(stringResource(Res.string.common_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { resetTarget = null }) {
                    Text(stringResource(Res.string.common_cancel))
                }
            },
        )
    }
        }
    }
}
