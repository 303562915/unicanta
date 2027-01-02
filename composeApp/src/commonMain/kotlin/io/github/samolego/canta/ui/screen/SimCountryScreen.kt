package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.core.sim.SimCarrierConfig
import io.github.samolego.canta.core.sim.SimCardInfo
import io.github.samolego.canta.util.ioDispatcher
import io.github.samolego.canta.util.platformSynchronized
import io.github.samolego.canta.core.sim.SimSlots
import io.github.samolego.canta.core.sim.SimBlock
import io.github.samolego.canta.core.sim.SimWrite
import io.github.samolego.canta.data.sim.CountryPresets
import io.github.samolego.canta.data.sim.PresetCarriers
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.sim_saved
import io.github.samolego.canta.generated.resources.sim_read_failed
import io.github.samolego.canta.generated.resources.sim_failed
import io.github.samolego.canta.generated.resources.sim_failed_detail_title
import io.github.samolego.canta.generated.resources.sim_copy_detail
import io.github.samolego.canta.generated.resources.sim_reset_done
import io.github.samolego.canta.generated.resources.sim_reset
import io.github.samolego.canta.generated.resources.sim_reset_confirm
import io.github.samolego.canta.generated.resources.sim_need_runtime
import io.github.samolego.canta.generated.resources.sim_need_permission
import io.github.samolego.canta.generated.resources.sim_no_sim
import io.github.samolego.canta.generated.resources.sim_no_cards_loaded
import io.github.samolego.canta.generated.resources.sim_section_target
import io.github.samolego.canta.generated.resources.sim_section_override
import io.github.samolego.canta.generated.resources.common_cancel
import io.github.samolego.canta.generated.resources.common_confirm
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    fun begin(): Boolean = platformSynchronized(this) {
        if (running) return@platformSynchronized false
        running = true
        true
    }
    fun end() = platformSynchronized(this) { running = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SimCountryScreen(onNavigateBack: () -> Unit, platform: CantaPlatform) {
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
    var pendingStatusMessage by remember { mutableStateOf<String?>(null) }
    var resetTarget by remember { mutableStateOf<SimCardInfo?>(null) }
    // Full text of the last failure, so the banner can offer a copyable detail instead of the
    // two truncated lines it has room for.
    var errorDetail by remember { mutableStateOf<String?>(null) }
    val savedText = stringResource(Res.string.sim_saved)
    val resetDoneText = stringResource(Res.string.sim_reset_done)
    val noRuntimeText = stringResource(Res.string.sim_need_runtime)
    val noSimText = stringResource(Res.string.sim_no_sim)
    val noPermissionText = stringResource(Res.string.sim_need_permission)
    val noUsableCardText = stringResource(Res.string.sim_no_cards_loaded)
    val readFailedText = stringResource(Res.string.sim_read_failed)
    val failedPrefix = stringResource(Res.string.sim_failed, "")
    val slotDrafts = remember { mutableStateMapOf<Int, SlotFormDraft>() }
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

    LaunchedEffect(statusMessage, statusIsError) {
        val message = statusMessage ?: return@LaunchedEffect
        // Failures stay until dismissed: they carry the copyable diagnosis.
        if (statusIsError) return@LaunchedEffect
        kotlinx.coroutines.delay(2800)
        if (statusMessage == message) statusMessage = null
    }
    LaunchedEffect(refreshTrigger) {
        isLoadingSimCards = true; simCardsError = null
        runCatching { withContext(ioDispatcher) { SimCarrierConfig.slots() } }
            .onSuccess { result -> when (result) {
                is SimSlots.Loaded -> { simCards = result.slots; simCardsError = if (result.slots.isEmpty()) noUsableCardText else null }
                is SimSlots.Blocked -> { simCards = emptyList(); simCardsError = when (result.reason) {
                    SimBlock.NO_RUNTIME -> noRuntimeText
                    SimBlock.NO_PERMISSION -> noPermissionText
                    SimBlock.NO_SIM -> noSimText
                    SimBlock.READ_FAILED -> readFailedText
                } }
            } }.onFailure { simCardsError = it.message ?: readFailedText }
        isLoadingSimCards = false
        pendingStatusMessage?.let { message ->
            statusIsError = false
            statusMessage = message
            pendingStatusMessage = null
        }
    }
    LaunchedEffect(simCards, selectedSlot) {
        if (simCards.isEmpty()) { selectedSimCard = null; return@LaunchedEffect }
        val slot = selectedSlot ?: simCards.minByOrNull { it.slot }?.slot
        if (selectedSlot == null && slot != null) selectedSlot = slot
        val next = simCards.find { it.slot == slot } ?: simCards.first()
        if (selectedSimCard?.slot != next.slot) switchToSim(next) else selectedSimCard = next
    }
    val saveSim: (SimCardInfo) -> Unit = { sim ->
        if (!isApplyingConfig && SimOperationState.begin()) {
            val carrierName = if (selectedCarrier?.name == "自定义") customCarrierName.takeIf(String::isNotEmpty) else selectedCarrier?.displayName
            val countryCode = if (isCustomCountryCode) customCountryCode.takeIf { it.length == 2 } else selectedCountryCode
            coroutineScope.launch {
                isApplyingConfig = true; activeAction = "save"
                try { when (val result = withContext(ioDispatcher) { SimCarrierConfig.apply(sim.subId, countryCode, carrierName) }) {
                    SimWrite.Ok -> { slotDrafts[sim.slot] = currentDraft(); pendingStatusMessage = savedText; refreshSimCards() }
                    is SimWrite.Refused -> error(result.message)
                } } catch (e: Exception) {
                    val text = failedPrefix + (e.message ?: e.toString())
                    statusIsError = true; statusMessage = text; errorDetail = text
                }
                finally { SimOperationState.end(); isApplyingConfig = false; activeAction = null }
            }
        }
    }
    val resetSim: (SimCardInfo) -> Unit = { sim ->
        if (!isApplyingConfig && SimOperationState.begin()) coroutineScope.launch {
            isApplyingConfig = true; activeAction = "reset"
            try { when (val result = withContext(ioDispatcher) { SimCarrierConfig.reset(sim.subId) }) {
                SimWrite.Ok -> { pendingStatusMessage = resetDoneText; refreshSimCards(); slotDrafts.remove(sim.slot); selectedCountryCode = ""; customCountryCode = ""; isCustomCountryCode = false; selectedCarrier = null; customCarrierName = "" }
                is SimWrite.Refused -> error(result.message)
            } } catch (e: Exception) {
                val text = failedPrefix + (e.message ?: e.toString())
                statusIsError = true; statusMessage = text; errorDetail = text
            }
            finally { SimOperationState.end(); isApplyingConfig = false; activeAction = null }
        }
    }
    val requestAccess: () -> Unit = { coroutineScope.launch { SimCarrierConfig.requestAccess(); refreshSimCards() } }

    val effectiveSim = selectedSimCard ?: simCards.firstOrNull()
    Scaffold(Modifier.fillMaxSize(), containerColor = MaterialTheme.colorScheme.background) { innerPadding ->
        Box(Modifier.fillMaxSize().padding(innerPadding).statusBarsPadding()) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 88.dp)) {
                NrfrHeader(onNavigateBack, { refreshSimCards() }, !isLoadingSimCards && !isApplyingConfig)
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CurrentConfigsOverview(simCards, isLoadingSimCards, simCardsError, needsPermission = simCardsError == noPermissionText, onRequestAccess = requestAccess)
                    SectionLabel(stringResource(Res.string.sim_section_target))
                    SimCardSelector(simCards, effectiveSim, isSimCardMenuExpanded, { isSimCardMenuExpanded = it }, ::switchToSim)
                    SectionLabel(stringResource(Res.string.sim_section_override))
                    CountryCodeSelector(selectedCountryCode, isCustomCountryCode, customCountryCode, isCountryCodeMenuExpanded, { isCountryCodeMenuExpanded = it }, { code -> selectedCountryCode = code; isCustomCountryCode = false; if (selectedCarrier?.region != code) { selectedCarrier = null; customCarrierName = "" } }, { isCustomCountryCode = true; selectedCountryCode = customCountryCode })
                    if (isCustomCountryCode) CustomCountryCodeInput(customCountryCode) { value ->
                        if (value.length <= 2 && value.all(Char::isLetter)) {
                            customCountryCode = value.uppercase()
                            selectedCountryCode = value.uppercase()
                        }
                    }
                    CarrierSelector(selectedCarrier, selectedCountryCode, isCustomCountryCode, isCarrierMenuExpanded, { isCarrierMenuExpanded = it }) { preset -> selectedCarrier = preset; customCarrierName = preset.displayName; if (preset.region.length == 2) { selectedCountryCode = preset.region; isCustomCountryCode = false } }
                    if (selectedCarrier?.name == "自定义") CustomCarrierNameInput(customCarrierName) { customCarrierName = it }
                    Spacer(Modifier.height(16.dp))
                }
            }
            SoftStatusBanner(statusMessage, statusIsError, {
                if (statusIsError && statusMessage != null) errorDetail = statusMessage else statusMessage = null
            }, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(horizontal = 24.dp).padding(bottom = 72.dp))
            ActionButtons(effectiveSim, selectedCountryCode, isCustomCountryCode, customCountryCode, selectedCarrier, customCarrierName, isApplyingConfig, activeAction, { resetTarget = it }, saveSim, Modifier.align(Alignment.BottomCenter))
        }
    }
    errorDetail?.let { detail ->
        AlertDialog(
            onDismissRequest = { errorDetail = null },
            title = { Text(stringResource(Res.string.sim_failed_detail_title)) },
            text = {
                SelectionContainer {
                    Text(detail, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    platform.copyToClipboard(detail)
                    errorDetail = null
                    statusMessage = null
                }) {
                    Text(stringResource(Res.string.sim_copy_detail))
                }
            },
            dismissButton = {
                TextButton(onClick = { errorDetail = null }) {
                    Text(stringResource(Res.string.common_cancel))
                }
            },
        )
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
