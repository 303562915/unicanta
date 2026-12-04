package io.github.samolego.canta.ui.screen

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

/** 上一次写入 / 还原的结果，留在页面底部，直到下一次动作把它换掉。 */
private sealed interface SimReport {
    data object Saved : SimReport
    data object Reset : SimReport
    data class Failed(val message: String) : SimReport
}

/**
 * SIM 卡国家码 / 运营商名称覆盖——[Nrfr](https://github.com/Ackites/Nrfr) 那一页的移植版。
 *
 * 布局照原项目：选卡 → 看当前覆盖 → 选国家码 → 选运营商 → 还原 / 保存。原项目那一页是独立 App
 * 的主页，这里改成工具页里的一行点进来，所以顶栏带返回箭头，底栏不出现。
 *
 * 免 root：写的是 `carrier_config` 服务的覆盖配置，调用以 Shizuku 的身份执行。没运行 / 没授权 /
 * 没插卡 / 读不到配置四种情况各给一句话和一个动作，不把它们混成一句"失败了"。
 */
@Composable
fun SimCountryScreen(onNavigateBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var reading by remember { mutableStateOf(true) }
    var state by remember { mutableStateOf<SimSlots?>(null) }
    var selectedSubId by remember { mutableStateOf<Int?>(null) }
    // 选择器里的值：null = 不设置这一项（也就不会覆盖系统默认）。
    var countryCode by remember { mutableStateOf<String?>(null) }
    var countryIsCustom by remember { mutableStateOf(false) }
    var customCountry by remember { mutableStateOf("") }
    var carrier by remember { mutableStateOf<SimCarrierPreset?>(null) }
    var customCarrier by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf<SimReport?>(null) }

    /** 把选择器初始化成这张卡**已经写着**的覆盖配置，免得一进来就是空的、以为没设置过。 */
    fun seed(slot: SimSlot) {
        countryIsCustom = false
        countryCode = slot.countryIso?.uppercase()
        customCountry = ""
        val written = slot.carrierOverride
        // 写进去的是英文名：能对上预设就把那一项选中，对不上（自己填的）就当"自定义"。
        val known = written?.let { name ->
            SimPresets.carriers.firstOrNull { it.english.equals(name, ignoreCase = true) }
        }
        carrier = known ?: if (written != null) SimPresets.customCarrier else null
        customCarrier = if (known == null) written.orEmpty() else ""
    }

    suspend fun load() {
        reading = true
        val result = SimCarrierConfig.slots()
        state = result
        if (result is SimSlots.Loaded) {
            val keep = result.slots.firstOrNull { it.subId == selectedSubId } ?: result.slots.first()
            selectedSubId = keep.subId
            seed(keep)
        }
        reading = false
    }

    LaunchedEffect(Unit) { load() }

    /** 只有真有东西可写时才发：两项都没选就按下按钮，等于调一次空覆盖。 */
    fun save(slot: SimSlot) {
        val iso = if (countryIsCustom) customCountry.trim().takeIf { it.length == 2 }?.uppercase() else countryCode
        val name = if (carrier?.isCustom == true) {
            customCarrier.trim().takeIf { it.isNotEmpty() }
        } else {
            carrier?.english?.takeIf { it.isNotBlank() }
        }
        if (iso == null && name == null) return
        scope.launch {
            busy = true
            report = when (val result = SimCarrierConfig.apply(slot.subId, iso, name)) {
                SimWrite.Ok -> SimReport.Saved
                is SimWrite.Refused -> SimReport.Failed(result.message)
            }
            busy = false
            load()
        }
    }

    fun reset(slot: SimSlot) {
        scope.launch {
            busy = true
            report = when (val result = SimCarrierConfig.reset(slot.subId)) {
                SimWrite.Ok -> SimReport.Reset
                is SimWrite.Refused -> SimReport.Failed(result.message)
            }
            busy = false
            load()
        }
    }

    fun grant() {
        scope.launch {
            SimCarrierConfig.requestAccess()
            load()
        }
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
                null, is SimSlots.Blocked -> {
                    item(key = "blocked") {
                        val reason = (current as? SimSlots.Blocked)?.reason
                        BlockCard(
                            reason = reason,
                            reading = reading || current == null,
                            onGrant = ::grant,
                            onRetry = { scope.launch { load() } },
                        )
                    }
                }

                is SimSlots.Loaded -> {
                    val slots = current.slots
                    val slot = slots.firstOrNull { it.subId == selectedSubId } ?: slots.first()

                    item(key = "slot-picker") {
                        PickerField(
                            label = stringResource(Res.string.sim_slot),
                            value = slotLabel(slot),
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        ) { close ->
                            slots.forEach { option ->
                                DropdownMenuItem(
                                    text = { Text(slotLabel(option)) },
                                    onClick = {
                                        selectedSubId = option.subId
                                        report = null
                                        seed(option)
                                        close()
                                    },
                                )
                            }
                        }
                    }

                    item(key = "current") { CurrentConfigCard(slot) }

                    item(key = "country-picker") {
                        // 这两句先读成字符串：`ifBlank { }` / `?:` 的 lambda 不是 @Composable 上下文，
                        // 在里面调 stringResource 编译不过。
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
                            // 「不设置」放最前面：想撤掉这一项的人不用先滚过二十八个国家。
                            DropdownMenuItem(
                                text = { Text(stringResource(Res.string.sim_country_unset)) },
                                onClick = {
                                    countryCode = null
                                    countryIsCustom = false
                                    close()
                                },
                            )
                            SimPresets.countries.forEach { option ->
                                DropdownMenuItem(
                                    text = { Text("${option.name} (${option.code})") },
                                    onClick = {
                                        countryCode = option.code
                                        countryIsCustom = false
                                        close()
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(stringResource(Res.string.sim_custom)) },
                                onClick = {
                                    countryIsCustom = true
                                    close()
                                },
                            )
                        }
                    }

                    if (countryIsCustom) {
                        item(key = "custom-country") {
                            OutlinedTextField(
                                value = customCountry,
                                onValueChange = { text ->
                                    // 两位字母就是全部内容：多打的、数字、空格一律不收，省得提交前再判一次。
                                    customCountry = text.filter { it.isLetter() }.take(2).uppercase()
                                },
                                singleLine = true,
                                label = { Text(stringResource(Res.string.sim_custom_country)) },
                                keyboardOptions = KeyboardOptions(
                                    capitalization = KeyboardCapitalization.Characters,
                                    imeAction = ImeAction.Done,
                                ),
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                            )
                        }
                    }

                    item(key = "carrier-picker") {
                        val customLabel = stringResource(Res.string.sim_custom)
                        val unsetLabel = stringResource(Res.string.sim_carrier_unset)
                        PickerField(
                            label = stringResource(Res.string.sim_carrier),
                            value = when {
                                carrier?.isCustom == true -> customCarrier.ifBlank { customLabel }
                                carrier != null -> carrier?.name.orEmpty()
                                else -> unsetLabel
                            },
                            dim = carrier == null,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        ) { close ->
                            DropdownMenuItem(
                                text = { Text(stringResource(Res.string.sim_carrier_unset)) },
                                onClick = {
                                    carrier = null
                                    close()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(Res.string.sim_custom)) },
                                onClick = {
                                    carrier = SimPresets.customCarrier
                                    close()
                                },
                            )
                            // 按地区分组，组名用国家的中文名，和原项目一样。
                            SimPresets.carriersByRegion().forEach { (region, presets) ->
                                Text(
                                    text = SimPresets.regionName(region),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 2.dp),
                                )
                                presets.forEach { preset ->
                                    DropdownMenuItem(
                                        text = { Text(preset.name) },
                                        onClick = {
                                            carrier = preset
                                            customCarrier = preset.english
                                            close()
                                        },
                                    )
                                }
                            }
                        }
                    }

                    if (carrier?.isCustom == true) {
                        item(key = "custom-carrier") {
                            OutlinedTextField(
                                value = customCarrier,
                                onValueChange = { customCarrier = it },
                                singleLine = true,
                                label = { Text(stringResource(Res.string.sim_custom_carrier)) },
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                            )
                        }
                    }

                    item(key = "actions") {
                        val iso = if (countryIsCustom) {
                            customCountry.trim().takeIf { it.length == 2 }
                        } else {
                            countryCode
                        }
                        val name = if (carrier?.isCustom == true) {
                            customCarrier.trim().takeIf { it.isNotEmpty() }
                        } else {
                            carrier?.english?.takeIf { it.isNotBlank() }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedButton(
                                onClick = { reset(slot) },
                                enabled = !busy,
                                modifier = Modifier.weight(1f),
                            ) { Text(stringResource(Res.string.sim_reset)) }
                            Button(
                                onClick = { save(slot) },
                                enabled = !busy && (iso != null || name != null),
                                modifier = Modifier.weight(1f),
                            ) { Text(stringResource(Res.string.sim_save)) }
                        }
                    }

                    item(key = "report") {
                        ReportLine(report = report, busy = busy)
                    }
                }
            }

            item(key = "bottom-space") { Spacer(modifier = Modifier.height(88.dp)) }
        }
    }
}

/** 一张卡在列表里的写法：`SIM 1 · CHN-UNICOM`，没读到运营商名就只写槽位。 */
@Composable
private fun slotLabel(slot: SimSlot): String = if (slot.carrierName.isBlank()) {
    stringResource(Res.string.sim_slot_plain, slot.slot)
} else {
    stringResource(Res.string.sim_slot_value, slot.slot, slot.carrierName)
}

/**
 * 一个可点的选择器：左边名字、当前值，右边下箭头；点开是 [menu] 给的菜单。
 *
 * 不用 `ExposedDropdownMenuBox`：那个组件的 `menuAnchor()` 在各版本 Material3 上签名反复改过，
 * 而这里要的只是"点一行、弹一列"，`Card + DropdownMenu` 就够，也不会把只读输入框做成焦点坑。
 */
@Composable
private fun PickerField(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    dim: Boolean = false,
    menu: @Composable (close: () -> Unit) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier = modifier.fillMaxWidth()) {
        Card(
            modifier = Modifier.fillMaxWidth().clickable { open = true },
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = value,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = if (dim) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    )
                }
                Icon(
                    imageVector = Icons.Default.ArrowDropDown,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            menu { open = false }
        }
    }
}

/** 这张卡现在写着什么覆盖配置。没有就直说没有，不留一张空卡让人猜。 */
@Composable
private fun CurrentConfigCard(slot: SimSlot) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
            Text(
                text = stringResource(Res.string.sim_current),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(modifier = Modifier.height(6.dp))
            if (!slot.hasOverride) {
                Text(
                    text = stringResource(Res.string.sim_no_override),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                // 不用 `?.let { }`：`let` 的 lambda 不是 @Composable 上下文，overrideRow 在里面调不起来。
                val iso = slot.countryIso
                val name = slot.carrierOverride
                if (iso != null) overrideRow(stringResource(Res.string.sim_country), iso)
                if (name != null) overrideRow(stringResource(Res.string.sim_carrier), name)
            }
        }
    }
}

@Composable
private fun overrideRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
        )
    }
}

/** 读不到 SIM 时那一张卡：一句为什么 + 一个该做的动作。 */
@Composable
private fun BlockCard(
    reason: SimBlock?,
    reading: Boolean,
    onGrant: () -> Unit,
    onRetry: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (reading) {
                CircularProgressIndicator(modifier = Modifier.size(26.dp))
            } else {
                Text(
                    text = when (reason) {
                        SimBlock.NO_RUNTIME -> stringResource(Res.string.sim_need_runtime)
                        SimBlock.NO_PERMISSION -> stringResource(Res.string.sim_need_permission)
                        SimBlock.NO_SIM -> stringResource(Res.string.sim_no_sim)
                        SimBlock.READ_FAILED, null -> stringResource(Res.string.sim_read_failed)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = if (reason == SimBlock.NO_PERMISSION) onGrant else onRetry) {
                    Text(
                        stringResource(
                            if (reason == SimBlock.NO_PERMISSION) Res.string.sim_grant else Res.string.sim_retry,
                        ),
                    )
                }
            }
        }
    }
}

/** 页面底部那一行结果：保存成功 / 已还原 / 失败原文。 */
@Composable
private fun ReportLine(report: SimReport?, busy: Boolean) {
    val text = when (val current = report) {
        null -> null
        SimReport.Saved -> stringResource(Res.string.sim_saved)
        SimReport.Reset -> stringResource(Res.string.sim_reset_done)
        is SimReport.Failed -> stringResource(Res.string.sim_failed, current.message)
    }
    when {
        busy -> Text(
            text = stringResource(Res.string.sim_working),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp),
        )

        text != null -> Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = if (report is SimReport.Failed) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.primary
            },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp),
        )
    }
}
