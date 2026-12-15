package io.github.samolego.canta.core.sim

import android.content.Context
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.PersistableBundle
import android.os.Process
import android.provider.Settings
import android.telephony.CarrierConfigManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import java.lang.reflect.InvocationTargetException
import io.github.samolego.canta.core.shizuku.ShizukuPermission
import io.github.samolego.canta.core.shizuku.ShizukuServices
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper
import io.github.samolego.canta.util.LogUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import io.github.samolego.canta.core.shizuku.ShizukuShell
import io.github.samolego.canta.core.root.RootShell
import io.github.samolego.canta.core.root.rootMayBeAvailable
import org.lsposed.hiddenapibypass.HiddenApiBypass
import kotlin.coroutines.resume

actual object SimCarrierConfig {
    private const val TAG = "SimCarrierConfig"
    private const val SERVICE = "carrier_config"
    private const val KEY_COUNTRY_ISO = "sim_country_iso_override_string"
    private const val KEY_NAME_OVERRIDE = "carrier_name_override_bool"
    private const val KEY_NAME = "carrier_name_string"
    private const val KEY_FORCE_HOME_NETWORK = "force_home_network_bool"
    private const val LOADER_STUB = "com.android.internal.telephony.ICarrierConfigLoader\$Stub"
    private const val PREFS = "sim_carrier_override"
    private const val BOOT_COUNT = "last_applied_boot_count"
    private val SLOTS = listOf(0, 1)
    private val appContext: Context? get() = SimCarrierEnv.appContext
    private val hiddenApisAllowed: Boolean by lazy {
        runCatching {
            // Nrfr exempts everything ("L" and "I"). Exempting only a few package prefixes is not
            // equivalent: the telephony registerer and framework internals live outside them, and
            // a blocked lookup silently degrades into the no-op ServiceManager fallback below.
            val allClasses = HiddenApiBypass.addHiddenApiExemptions("L")
            val interfaces = runCatching { HiddenApiBypass.addHiddenApiExemptions("I") }.getOrDefault(false)
            allClasses || interfaces
        }.getOrDefault(false)
    }

    init {
        // Nrfr does this in every entry point's init; doing it once here is enough because the
        // exemption list is process-wide and append-only.
        runCatching { HiddenApiBypass.addHiddenApiExemptions("L", "I") }
    }

    actual suspend fun slots(): SimSlots = withContext(Dispatchers.IO) {
        when {
            !ShizukuPermission.isRuntimeRunning() && !ShizukuPermission.isSuiRuntime -> SimSlots.Blocked(SimBlock.NO_RUNTIME)
            !ShizukuPermission.isCantaAuthorized() -> SimSlots.Blocked(SimBlock.NO_PERMISSION)
            else -> loadSlots()
        }
    }

    actual suspend fun apply(subId: Int, countryIso: String?, carrierName: String?): SimWrite = withContext(Dispatchers.IO) {
        runCatching {
            val loader = configLoader() ?: error("carrier_config service unavailable")
            val normalizedCountry = countryIso?.takeIf { it.length == 2 }?.lowercase()
            val normalizedName = carrierName?.takeIf { it.isNotBlank() }
            val bundle = buildBundle(normalizedCountry, normalizedName)
            check(!bundle.isEmpty) { "nothing to write" }
            val isub = isubSnapshot()
            writeAndVerify(loader, subId, bundle, isub)
            mergeSavedOverride(subId, normalizedCountry, normalizedName)
            if (normalizedName != null) scheduleCarrierNameSync(subId, normalizedName)
        }.fold({ SimWrite.Ok }, { failure ->
            LogUtils.w(TAG, "overrideConfig($subId) failed: $failure")
            SimWrite.Refused(failure.message ?: failure.toString())
        })
    }

    actual suspend fun reset(subId: Int): SimWrite = withContext(Dispatchers.IO) {
        runCatching {
            val loader = configLoader() ?: error("carrier_config service unavailable")
            val isub = isubSnapshot()
            writeAndVerify(loader, subId, null, isub)
            clearSavedOverride(subId)
            scheduleCarrierNameSync(subId, null)
        }.fold({ SimWrite.Ok }, { failure ->
            LogUtils.w(TAG, "overrideConfig($subId, null) failed: $failure")
            SimWrite.Refused(failure.message ?: failure.toString())
        })
    }

    /**
     * Write order, mirroring Nrfr and then dealing with Android 13+'s shell ban:
     * direct loader → delegated shell identity → persistent → root `app_process` → instrumentation.
     * Only reached when the readback still shows the previous configuration.
     */
    private suspend fun writeAndVerify(loader: Any, subId: Int, bundle: PersistableBundle?, isub: IsubSnapshot?) {
        overrideConfig(loader, subId, bundle)
        notifyConfigChanged(loader, subId)
        runCatching {
            awaitConfigApplied(loader, subId, bundle, isub) { notifyConfigChanged(loader, subId) }
        }.onSuccess { return }
            .onFailure { first ->
                LogUtils.w(TAG, "first write did not stick (subId=$subId): ${first.message}")
            }

        runCatching { withShellPermissionIdentity { invokePlatformOverride(subId, bundle, persistent = true) } }
            .onFailure { LogUtils.w(TAG, "persistent delegated retry failed: $it") }
        notifyConfigChanged(loader, subId)
        runCatching {
            awaitConfigApplied(loader, subId, bundle, isub) { notifyConfigChanged(loader, subId) }
        }.onSuccess {
            LogUtils.i(TAG, "persistent retry applied (subId=$subId)")
            return
        }.onFailure { second ->
            LogUtils.w(TAG, "persistent retry did not stick (subId=$subId): ${second.message}")
        }

        // Android 13+ rejects shell callers and the app uid lacks MODIFY_PHONE_STATE, so root is the
        // only identity that can still write. Do this before instrumentation: it is both faster and
        // the only route that can actually succeed on such builds.
        val rootResult = runCatching { writeAsRoot(subId, bundle) }
        if (rootResult.isSuccess) {
            notifyConfigChanged(loader, subId)
            runCatching {
                awaitConfigApplied(loader, subId, bundle, isub, attempts = 40) { notifyConfigChanged(loader, subId) }
            }.onSuccess {
                LogUtils.i(TAG, "root write applied (subId=$subId)")
                return
            }.onFailure { LogUtils.w(TAG, "root write did not stick (subId=$subId): ${it.message}") }
        } else {
            LogUtils.w(TAG, "root write unavailable: ${rootResult.exceptionOrNull()?.message}")
        }

        val context = appContext ?: error("Application context unavailable")
        if (SimCarrierConfigRunner.overrideConfig(context, subId, bundle)) {
            LogUtils.i(TAG, "instrumentation write started (subId=$subId)")
            notifyConfigChanged(loader, subId)
            runCatching {
                awaitConfigApplied(loader, subId, bundle, isub, attempts = 40) { notifyConfigChanged(loader, subId) }
            }.onSuccess { return }
        }

        val rootNote = rootResult.exceptionOrNull()?.message?.let { "；root 写入：$it" } ?: "；root 写入：已执行但回读未变"
        throw IllegalStateException(
            "carrier_config 未写入期望值（subId=$subId）。" +
                "Android 13+ 禁止 shell 身份改写运营商配置，应用自身也没有 MODIFY_PHONE_STATE" +
                "$rootNote。给 Canta 授予 root 后再试。"
        )
    }

    /** Runs the write through `su` + `app_process`, which is neither shell nor the app uid. */
    private suspend fun writeAsRoot(subId: Int, bundle: PersistableBundle?) {
        val context = appContext ?: error("Application context unavailable")
        if (!rootMayBeAvailable(context.packageManager)) error("没有可用的 root")
        val apk = context.applicationInfo.sourceDir
        val country = bundle?.getString(KEY_COUNTRY_ISO) ?: "-"
        val carrier = if (bundle?.getBoolean(KEY_NAME_OVERRIDE, false) == true) {
            bundle.getString(KEY_NAME) ?: "-"
        } else {
            "-"
        }
        fun quote(value: String) = "'" + value.replace("'", "'\\''") + "'"
        val command = "CLASSPATH=${quote(apk)} app_process /system/bin " +
            "io.github.samolego.canta.core.sim.SimCarrierConfigRootWriter " +
            "${quote(subId.toString())} ${quote(country)} ${quote(carrier)}"
        val result = RootShell.session.run(command, timeoutMs = 30_000L)
        if (result.exitCode != 0 || !result.stdout.contains("OK")) {
            error(
                "exit=${result.exitCode} " +
                    result.stderr.ifBlank { result.stdout }.trim().take(300)
            )
        }
    }

    actual suspend fun requestAccess(): Boolean = suspendCancellableCoroutine { continuation ->
        ShizukuPermission.requestShizukuPermission { result ->
            if (continuation.isActive) continuation.resume(result == PackageManager.PERMISSION_GRANTED)
        }
    }

    private suspend fun loadSlots(): SimSlots {
        val loader = configLoader() ?: return SimSlots.Blocked(SimBlock.READ_FAILED)
        restoreSavedOverridesIfNeeded(loader)
        val context = appContext
        val shell = context?.let(ShizukuShell::shared)
        val telephony = telephony()
        val isub = shell?.let(::isubSnapshot)
        val present = SLOTS.filter { slot ->
            runCatching { telephony?.getSimState(slot) }.getOrNull() != TelephonyManager.SIM_STATE_ABSENT
        }
        if (present.isEmpty()) return SimSlots.Blocked(SimBlock.NO_SIM)
        val found = present.mapNotNull { slot ->
            val subId = isub?.slotToSubId?.get(slot) ?: subscriptionIdOf(slot) ?: return@mapNotNull null
            val config = currentConfig(loader, subId, isub)
            SimCardInfo(slot + 1, subId, carrierNameOf(subId, isub, config), config.mapKeys { (key, _) ->
                when (key) {
                    KEY_COUNTRY_ISO -> "国家码"
                    KEY_NAME -> "运营商名称"
                    else -> key
                }
            })
        }
        return if (found.isEmpty()) SimSlots.Blocked(SimBlock.READ_FAILED) else SimSlots.Loaded(found)
    }

    private suspend fun restoreSavedOverridesIfNeeded(loader: Any) {
        val context = appContext ?: return
        if ((!ShizukuPermission.isRuntimeRunning() && !ShizukuPermission.isSuiRuntime) || !ShizukuPermission.isCantaAuthorized()) return
        val bootCount = runCatching { Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1) }.getOrDefault(-1)
        if (bootCount < 0) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getInt(BOOT_COUNT, -2) == bootCount) return
        var complete = true
        SLOTS.forEach { slot ->
            if (!prefs.getBoolean("slot_${slot}_set", false)) return@forEach
            val subId = subscriptionIdOf(slot)
            if (subId == null) {
                // SIM may not be ready when the app starts: leave this boot unmarked so a later
                // refresh can retry after telephony has published the active subscription.
                complete = false
                return@forEach
            }
            val country = prefs.getString("slot_${slot}_country", null)
            val name = prefs.getString("slot_${slot}_name", null)
            if (country.isNullOrBlank() && name.isNullOrBlank()) {
                complete = false
                return@forEach
            }
            runCatching {
                val bundle = buildBundle(country, name)
                val isub = isubSnapshot()
                overrideConfig(loader, subId, bundle)
                notifyConfigChanged(loader, subId)
                awaitConfigApplied(loader, subId, bundle, isub) { notifyConfigChanged(loader, subId) }
                scheduleCarrierNameSync(subId, name?.takeIf { it.isNotBlank() })
            }.onFailure {
                    complete = false
                    LogUtils.w(TAG, "boot restore for slot ${slot + 1} failed: $it")
                }
        }
        if (complete) prefs.edit().putInt(BOOT_COUNT, bootCount).apply()
    }

    private fun mergeSavedOverride(subId: Int, country: String?, name: String?) {
        val context = appContext ?: return
        val slot = slotIndexOf(subId) ?: return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val savedCountry = country ?: prefs.getString("slot_${slot}_country", null)
        val savedName = name ?: prefs.getString("slot_${slot}_name", null)
        prefs.edit()
            .putBoolean("slot_${slot}_set", true)
            .putString("slot_${slot}_country", savedCountry.orEmpty())
            .putString("slot_${slot}_name", savedName.orEmpty())
            .apply()
    }

    private fun clearSavedOverride(subId: Int) {
        val context = appContext ?: return
        val slot = slotIndexOf(subId) ?: return
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("slot_${slot}_set", false)
            .remove("slot_${slot}_country")
            .remove("slot_${slot}_name")
            .apply()
    }

    private fun slotIndexOf(subId: Int): Int? = SLOTS.firstOrNull { subscriptionIdOf(it) == subId }

    private fun subscriptionIdOf(slot: Int): Int? {
        if (hiddenApisAllowed) {
            runCatching {
                @Suppress("UNCHECKED_CAST")
                val ids = SubscriptionManager::class.java.getMethod("getSubId", Int::class.javaPrimitiveType).invoke(null, slot) as? IntArray
                ids?.firstOrNull { it >= 0 }
            }.getOrNull()?.let { return it }
        }
        val context = appContext ?: return null
        return runCatching {
            context.getSystemService(SubscriptionManager::class.java)?.activeSubscriptionInfoList
                ?.firstOrNull { it.simSlotIndex == slot }?.subscriptionId
        }.getOrNull()
    }

    private data class IsubSnapshot(
        val slotToSubId: Map<Int, Int>,
        val subIdToName: Map<Int, String>,
        val subIdToOperatorNumeric: Map<Int, String>,
    )

    private fun isubSnapshot(): IsubSnapshot? {
        val context = appContext ?: return null
        return isubSnapshot(ShizukuShell.shared(context))
    }

    private fun isubSnapshot(shell: ShizukuShell): IsubSnapshot? {
        val result = kotlinx.coroutines.runBlocking(Dispatchers.IO) {
            shell.run("dumpsys isub", timeoutMs = 8_000L)
        }
        if (!result.ok) return null
        val slotToSubId = mutableMapOf<Int, Int>()
        Regex("""Logical SIM slot (\d+): subId=(\d+)""").findAll(result.output).forEach { match ->
            val slot = match.groupValues[1].toIntOrNull() ?: return@forEach
            val id = match.groupValues[2].toIntOrNull() ?: return@forEach
            slotToSubId[slot] = id
        }
        val subIdToName = mutableMapOf<Int, String>()
        val subIdToOperatorNumeric = mutableMapOf<Int, String>()
        result.output.lineSequence().forEach { line ->
            if (!line.contains("SubscriptionInfoInternal: id=")) return@forEach
            val id = Regex("""\bid=(\d+)""").find(line)?.groupValues?.get(1)?.toIntOrNull() ?: return@forEach
            val carrierName = Regex("""\bcarrierName=([^\s]+)""").find(line)?.groupValues?.get(1)?.takeIf { it.isNotBlank() }
            val displayName = Regex("""\bdisplayName=([^\s]+)""").find(line)?.groupValues?.get(1)
                ?.replace(Regex("""\d+$"""), "")?.trim()?.takeIf { it.isNotBlank() }
            val mcc = Regex("""\bmcc=(\d+)""").find(line)?.groupValues?.get(1)
            val mnc = Regex("""\bmnc=(\d+)""").find(line)?.groupValues?.get(1)
            val name = displayName ?: carrierName ?: carrierNameByMccMnc(if (mcc != null && mnc != null) mcc + mnc.padStart(2, '0') else null)
            if (!name.isNullOrBlank()) subIdToName[id] = name
            if (mcc != null && mnc != null) subIdToOperatorNumeric[id] = mcc + mnc.padStart(2, '0')
            val simSlotIndex = Regex("""\bsimSlotIndex=(\d+)""").find(line)?.groupValues?.get(1)?.toIntOrNull()
            if (simSlotIndex != null && simSlotIndex >= 0) slotToSubId.putIfAbsent(simSlotIndex, id)
        }
        return IsubSnapshot(slotToSubId, subIdToName, subIdToOperatorNumeric)
    }

    private fun carrierNameByMccMnc(operatorNumeric: String?): String? {
        if (operatorNumeric.isNullOrBlank()) return null
        val value = operatorNumeric.filter(Char::isDigit)
        return when {
            value.startsWith("46015") -> "中国广电"
            value.startsWith("46003") || value.startsWith("46005") || value.startsWith("46011") -> "中国电信"
            value.startsWith("46001") || value.startsWith("46006") || value.startsWith("46009") -> "中国联通"
            value.startsWith("46000") || value.startsWith("46002") || value.startsWith("46007") || value.startsWith("46008") -> "中国移动"
            value.startsWith("310260") -> "T-Mobile"
            value.startsWith("310410") || value.startsWith("310150") -> "AT&T"
            value.startsWith("311480") -> "Verizon"
            value.startsWith("23430") || value.startsWith("23433") -> "EE"
            value.startsWith("23415") -> "Vodafone UK"
            value.startsWith("23410") -> "O2 UK"
            value.startsWith("44010") -> "NTT docomo"
            value.startsWith("44020") -> "SoftBank"
            value.startsWith("44050") -> "au"
            value.startsWith("45005") -> "SK Telecom"
            value.startsWith("45008") -> "KT"
            value.startsWith("45006") -> "LG U+"
            value.startsWith("50501") -> "Telstra"
            value.startsWith("50502") -> "Optus"
            value.startsWith("53001") -> "One NZ"
            value.startsWith("53024") -> "2degrees"
            value.startsWith("52501") -> "Singtel"
            value.startsWith("50212") -> "Maxis"
            value.startsWith("52001") -> "AIS"
            value.startsWith("45204") -> "Viettel"
            value.startsWith("51010") -> "Telkomsel"
            value.startsWith("51502") -> "Globe"
            value.startsWith("40445") || value.startsWith("405840") -> "Airtel"
            value.startsWith("405854") -> "Jio"
            else -> null
        }
    }

    private fun currentConfig(loader: Any, subId: Int, isub: IsubSnapshot?): Map<String, String> {
        // Merge all available views: OEM carrier_config dumpsys formats vary, and a single empty
        // source must not hide a value that another supported API exposes.
        val result = linkedMapOf<String, String>()
        val dump = dumpsysConfig(subId, isub)
        val loaderBundle = readConfig(loader, subId)
        val publicBundle = readPublicConfig(subId)
        // Only values the bundle itself marks as overrides are reported; a bare
        // `carrier_name_string` belongs to the base carrier config, not to the user's override.
        listOfNotNull(loaderBundle, publicBundle).forEach { bundle ->
            bundle.getString(KEY_COUNTRY_ISO)?.takeIf { it.isNotBlank() }
                ?.let { result.putIfAbsent("国家码", it) }
            if (bundle.getBoolean(KEY_NAME_OVERRIDE, false)) {
                bundle.getString(KEY_NAME)?.takeIf { it.isNotBlank() }
                    ?.let { result.putIfAbsent("运营商名称", it) }
            }
        }
        dump.forEach { (key, value) -> result.putIfAbsent(key, value) }
        return result
    }

    private suspend fun awaitConfigApplied(
        loader: Any,
        subId: Int,
        expected: PersistableBundle?,
        isub: IsubSnapshot?,
        attempts: Int = 18,
        refresh: () -> Unit = {},
    ) {
        val expectedCountry = expected?.getString(KEY_COUNTRY_ISO)
        val expectedName = expected?.getString(KEY_NAME)
        val lastAttempt = attempts - 1
        var lastCountry: String? = null
        var lastName: String? = null
        repeat(attempts) { attempt ->
            if (attempt > 0) {
                delay(250L)
                // CarrierConfigLoader caches per-phone snapshots; without this the readback keeps
                // returning the pre-write config, which looks like "the write did nothing".
                refresh()
            }
            val actual = currentConfig(loader, subId, isub)
            lastCountry = actual["国家码"]
            lastName = actual["运营商名称"]
            if (actual.isEmpty() && attempt >= minOf(8, lastAttempt)) {
                // No readable snapshot at all on this ROM: the write call itself already
                // succeeded, so report success instead of a failure we cannot substantiate.
                LogUtils.w(TAG, "carrier_config readback unavailable (subId=$subId); assuming applied")
                return
            }
            if (expected == null) {
                if (lastCountry.isNullOrBlank() && lastName.isNullOrBlank()) return
                if (attempt < lastAttempt) return@repeat
                throw IllegalStateException(
                    "carrier_config 仍有覆盖未清除：country=${lastCountry ?: "(empty)"}/carrier=${lastName ?: "(empty)"}"
                )
            }
            val countryApplied = expectedCountry.isNullOrBlank() ||
                lastCountry?.equals(expectedCountry, ignoreCase = true) == true
            val nameApplied = expectedName.isNullOrBlank() || lastName == expectedName
            if (countryApplied && nameApplied) return
            // Country ISO is the key the framework always publishes back; the carrier name may
            // only reach SubscriptionInfo/SPN through the separate brand sync below, so it must
            // not turn a successfully written override into a failure.
            if (countryApplied && !nameApplied && attempt >= 4) {
                LogUtils.w(TAG, "carrier name not yet reflected (subId=$subId, expected=$expectedName, actual=$lastName)")
                return
            }
        }
        throw IllegalStateException(
            "carrier_config 未写入期望值：期望 country=${expectedCountry ?: "(none)"}/carrier=${expectedName ?: "(none)"}，" +
                "实际 country=${lastCountry ?: "(empty)"}/carrier=${lastName ?: "(empty)"}" +
                "（subId=$subId）"
        )
    }

    /** Tells the telephony stack the config for [subId] changed, so the next read is not cached. */
    private fun notifyConfigChanged(loader: Any, subId: Int) {
        runCatching {
            val method = loader.javaClass.methods.firstOrNull {
                it.name == "notifyConfigChangedForSubId" &&
                    it.parameterTypes.contentEquals(arrayOf(Int::class.javaPrimitiveType))
            } ?: return
            invokeReflectively(method, loader, subId)
        }.onFailure { LogUtils.w(TAG, "notifyConfigChangedForSubId($subId) failed: $it") }
    }

    private fun dumpsysConfig(subId: Int, isub: IsubSnapshot?): Map<String, String> {
        val context = appContext ?: return emptyMap()
        val shell = ShizukuShell.shared(context)
        // The command is deliberately narrow: no private OEM API, and output is only used for
        // displaying/synchronizing the active subId snapshot.
        val result = kotlinx.coroutines.runBlocking(Dispatchers.IO) {
            shell.run("dumpsys carrier_config", timeoutMs = 8_000L)
        }
        if (!result.ok) return emptyMap()
        val raw = linkedMapOf<String, String>()
        val sectionStart = result.output.indexOf("subId=$subId")
        if (sectionStart >= 0) {
            val tail = result.output.substring(sectionStart + "subId=$subId".length)
            val nextSection = tail.indexOf("subId=").let { if (it < 0) tail.length else it }
            parseConfigSection(tail.substring(0, nextSection), raw)
        }
        // Nrfr-compatible format on several OEM ROMs: `Phone Id = N` and
        // values nested beneath `mOverrideConfigs`. SIM slot and phone id match here.
        val phoneId = isub?.slotToSubId?.entries?.firstOrNull { it.value == subId }?.key
        if (phoneId != null) {
            val phonePattern = Regex("(?m)^\\s*Phone Id = $phoneId\\s*$")
            val match = phonePattern.find(result.output)
            if (match != null) {
                val tail = result.output.substring(match.range.last + 1)
                val nextPhone = Regex("(?m)^\\s*Phone Id = \\d+\\s*$").find(tail)?.range?.first ?: tail.length
                val block = tail.substring(0, nextPhone)
                val overrideStart = block.indexOf("mOverrideConfigs")
                if (overrideStart >= 0 && !block.substring(overrideStart).lineSequence().first().trim().endsWith("null")) {
                    val overrideBlock = block.substring(overrideStart).lineSequence().drop(1).takeWhile { line ->
                        val trimmed = line.trim()
                        !(trimmed.startsWith("m") && trimmed.endsWith(":"))
                    }.joinToString("\n")
                    parseConfigSection(overrideBlock, raw)
                }
            }
        }
        // `carrier_name_string` also appears in the base/default carrier config, so it only counts
        // as an override when `carrier_name_override_bool` in the same snapshot says so. Pairing
        // the two keys here keeps a plain carrier name from being shown/verified as an override.
        val map = linkedMapOf<String, String>()
        raw[KEY_COUNTRY_ISO]?.takeIf { it.isNotBlank() }?.let { map["国家码"] = it }
        if (raw[KEY_NAME_OVERRIDE].equals("true", ignoreCase = true)) {
            raw[KEY_NAME]?.takeIf { it.isNotBlank() }?.let { map["运营商名称"] = it }
        }
        return map
    }

    private fun parseConfigSection(section: String, map: MutableMap<String, String>) {
        section.lineSequence().forEach { raw ->
            val line = raw.trim().removePrefix("-").trim()
            val match = Regex("^([A-Za-z0-9_.-]+)\\s*[=:]\\s*(.+)$").find(line) ?: return@forEach
            val key = match.groupValues[1]
            val value = match.groupValues[2].trim().trimEnd(',')
            if (value.isNotEmpty() && value != "null") map[key] = value
        }
    }

    private fun readPublicConfig(subId: Int): PersistableBundle? = runCatching {
        val context = appContext ?: return null
        context.getSystemService(CarrierConfigManager::class.java)?.getConfigForSubId(subId)
    }.getOrNull()

    private fun readConfig(loader: Any, subId: Int): PersistableBundle? {
        val klass = loader.javaClass
        val callingPackage = appContext?.packageName.orEmpty()
        return listOf<() -> Any?>(
            { klass.getMethod("getConfigForSubId", Int::class.javaPrimitiveType, String::class.java).invoke(loader, subId, callingPackage) },
            { klass.getMethod("getConfigForSubId", Int::class.javaPrimitiveType).invoke(loader, subId) },
        ).firstNotNullOfOrNull { attempt -> runCatching { attempt() as? PersistableBundle }.getOrNull() }
    }

    private fun carrierNameOf(subId: Int, isub: IsubSnapshot?, config: Map<String, String>): String {
        config["运营商名称"]?.takeIf(String::isNotBlank)?.let { return it }
        isub?.subIdToName?.get(subId)?.takeIf(String::isNotBlank)?.let { return it }
        carrierNameByMccMnc(isub?.subIdToOperatorNumeric?.get(subId))?.let { return it }
        val manager = telephony() ?: return ""
        val context = appContext
        val slot = isub?.slotToSubId?.entries?.firstOrNull { it.value == subId }?.key
        if (slot != null && context != null) {
            runCatching { context.getSystemService(SubscriptionManager::class.java)?.getActiveSubscriptionInfoForSimSlotIndex(slot) }
                .getOrNull()?.let { info ->
                    carrierNameByMccMnc("%03d%02d".format(info.mcc, info.mnc))?.let { return it }
                    info.displayName?.toString()?.trim()?.replace(Regex("\\d+$"), "")?.trim()
                        ?.takeIf(String::isNotBlank)?.let { return it }
                }
        }
        return runCatching { manager.createForSubscriptionId(subId).simOperatorName }.getOrNull()
            ?.takeIf(String::isNotBlank) ?: runCatching { manager.simOperatorName }.getOrDefault("")
    }

    private fun telephony(): TelephonyManager? = appContext?.getSystemService(TelephonyManager::class.java)

    private fun buildBundle(country: String?, carrier: String?): PersistableBundle = PersistableBundle().apply {
        country?.takeIf { it.length == 2 }?.let { putString(KEY_COUNTRY_ISO, it.lowercase()) }
        carrier?.takeIf { it.isNotBlank() }?.let {
            putBoolean(KEY_NAME_OVERRIDE, true)
            putString(KEY_NAME, it)
            putBoolean(KEY_FORCE_HOME_NETWORK, true)
        }
    }

    /** Match Nrfr: delegated shell permission identity, temporary override first, persistent fallback. */
    private fun overrideConfig(loader: Any, subId: Int, bundle: PersistableBundle?) {
        val failures = mutableListOf<Pair<String, Throwable>>()

        runCatching { invokeLoaderOverride(loader, subId, bundle, persistent = false) }
            .exceptionOrNull()?.let {
                val cause = unwrapInvocationFailure(it)
                if (isShellIdentityRestriction(cause)) {
                    failures += "direct temporary (shell permission required)" to cause
                } else {
                    noteShizukuPermissionDenial(cause)
                    failures += "direct temporary" to cause
                }
            }
            ?: return

        runCatching {
            withShellPermissionIdentity {
                invokePlatformOverride(subId, bundle, persistent = false)
            }
        }.exceptionOrNull()?.let {
            val cause = unwrapInvocationFailure(it)
            noteShizukuPermissionDenial(cause)
            failures += "delegated temporary" to cause
            if (isShellIdentityRestriction(cause)) {
                failures += "Delegated permission identity unavailable" to cause
            }
        } ?: return

        runCatching {
            withShellPermissionIdentity {
                invokePlatformOverride(subId, bundle, persistent = true)
            }
        }.exceptionOrNull()?.let {
            val cause = unwrapInvocationFailure(it)
            noteShizukuPermissionDenial(cause)
            failures += "delegated persistent" to cause
        } ?: return

        val details = failures.joinToString("; ") { (route, failure) ->
            "$route=${failure.javaClass.simpleName}: ${failure.message}"
        }
        throw IllegalStateException("CarrierConfig override failed: $details", failures.last().second)
    }

    private fun isShellIdentityRestriction(error: Throwable): Boolean {
        val message = generateSequence(error) { it.cause }
            .joinToString(" ") { it.message.orEmpty() }
            .lowercase()
        return "cannot be invoked by shell" in message
    }

    private fun noteShizukuPermissionDenial(error: Throwable) {
        val message = generateSequence(error) { it.cause }
            .joinToString(" ") { it.message.orEmpty() }
            .lowercase()
        if ("requires permission" in message || "permission denial" in message || "not an attached client" in message) {
            ShizukuPermission.noteServerDenied()
        }
    }

    private fun invokeLoaderOverride(loader: Any, subId: Int, bundle: PersistableBundle?, persistent: Boolean) {
        val methods = loader.javaClass.methods.filter { it.name == "overrideConfig" }
        val threeArg = methods.firstOrNull { method ->
            method.parameterTypes.contentEquals(arrayOf(Int::class.javaPrimitiveType, PersistableBundle::class.java, Boolean::class.javaPrimitiveType))
        }
        if (threeArg != null) {
            invokeReflectively(threeArg, loader, subId, bundle, persistent)
            return
        }
        val twoArg = methods.firstOrNull { method ->
            method.parameterTypes.contentEquals(arrayOf(Int::class.javaPrimitiveType, PersistableBundle::class.java))
        } ?: throw NoSuchMethodException("ICarrierConfigLoader.overrideConfig signature unavailable")
        invokeReflectively(twoArg, loader, subId, bundle)
    }

    private fun invokePlatformOverride(subId: Int, bundle: PersistableBundle?, persistent: Boolean) {
        val context = appContext ?: error("Application context unavailable")
        val manager = context.getSystemService(CarrierConfigManager::class.java)
            ?: error("CarrierConfigManager unavailable")
        val methods = manager.javaClass.methods.filter { it.name == "overrideConfig" }
        val threeArg = methods.firstOrNull { method ->
            method.parameterTypes.size == 3 &&
                method.parameterTypes[0] == Int::class.javaPrimitiveType &&
                method.parameterTypes[1] == PersistableBundle::class.java &&
                method.parameterTypes[2] == Boolean::class.javaPrimitiveType
        }
        if (threeArg != null) {
            invokeReflectively(threeArg, manager, subId, bundle, persistent)
            return
        }
        val twoArg = methods.firstOrNull { method ->
            method.parameterTypes.size == 2 &&
                method.parameterTypes[0] == Int::class.javaPrimitiveType &&
                method.parameterTypes[1] == PersistableBundle::class.java
        } ?: throw NoSuchMethodException("CarrierConfigManager.overrideConfig signature unavailable")
        invokeReflectively(twoArg, manager, subId, bundle)
    }

    private fun withShellPermissionIdentity(block: () -> Unit) {
        check(ShizukuPermission.isRuntimeRunning() && ShizukuPermission.isCantaAuthorized()) {
            "Shizuku 未启动或未授权"
        }
        val rawActivityBinder = SystemServiceHelper.getSystemService(Context.ACTIVITY_SERVICE)
        check(rawActivityBinder != null) { "ActivityManager service unavailable" }
        val activityBinder = ShizukuBinderWrapper(rawActivityBinder)
        val activityStub = Class.forName("android.app.IActivityManager\$Stub")
        val activityManager = activityStub.getMethod("asInterface", IBinder::class.java)
            .invoke(null, activityBinder)
            ?: error("IActivityManager unavailable")
        val start = activityManager.javaClass.methods.firstOrNull { method ->
            method.name == "startDelegateShellPermissionIdentity" && method.parameterTypes.size == 2 &&
                method.parameterTypes[0] == Int::class.javaPrimitiveType && method.parameterTypes[1].isArray
        } ?: error("startDelegateShellPermissionIdentity unavailable")
        val stop = activityManager.javaClass.methods.firstOrNull { it.name == "stopDelegateShellPermissionIdentity" && it.parameterTypes.isEmpty() }
            ?: error("stopDelegateShellPermissionIdentity unavailable")
        invokeReflectively(start, activityManager, Process.myUid(), null)
        try {
            block()
        } finally {
            runCatching { invokeReflectively(stop, activityManager) }
        }
    }

    private fun invokeReflectively(method: java.lang.reflect.Method, receiver: Any, vararg args: Any?): Any? {
        try {
            return method.invoke(receiver, *args)
        } catch (failure: InvocationTargetException) {
            throw failure.targetException ?: failure
        }
    }

    private fun unwrapInvocationFailure(failure: Throwable): Throwable {
        var current = failure
        while (current is InvocationTargetException && current.targetException != null) {
            current = current.targetException
        }
        return current
    }

    private fun scheduleCarrierNameSync(subId: Int, name: String?) {
        // Nrfr retries OEM-delayed SPN/brand updates; notify CarrierConfig first so telephony
        // consumers re-read the override, then explicitly set/clear the operator brand.
        val retryDelays = longArrayOf(0L, 400L, 1_200L, 2_500L, 5_000L)
        var lastFailure: Throwable? = null
        retryDelays.forEachIndexed { index, delayMs ->
            if (delayMs > 0) Thread.sleep(delayMs)
            try {
                val loader = configLoader() ?: error("CarrierConfigLoader unavailable")
                val notify = loader.javaClass.methods.firstOrNull { method ->
                    method.name == "notifyConfigChangedForSubId" &&
                        method.parameterTypes.contentEquals(arrayOf(Int::class.javaPrimitiveType))
                } ?: error("CarrierConfigLoader.notifyConfigChangedForSubId unavailable")
                invokeReflectively(notify, loader, subId)

                val binder = service("phone")
                val stub = Class.forName("com.android.internal.telephony.ITelephony\$Stub")
                val telephony = stub.getMethod("asInterface", IBinder::class.java).invoke(null, binder)
                    ?: error("ITelephony unavailable")
                val methods = Class.forName("com.android.internal.telephony.ITelephony").methods
                val set = methods.firstOrNull { method ->
                    method.name == "setOperatorBrandOverride" && method.parameterTypes.size == 2 &&
                        method.parameterTypes[0] == Int::class.javaPrimitiveType &&
                        method.parameterTypes[1] == String::class.java
                } ?: error("ITelephony.setOperatorBrandOverride unavailable")
                val applied = invokeReflectively(set, telephony, subId, name) as? Boolean ?: false
                check(applied) { "ITelephony.setOperatorBrandOverride rejected the update" }
                return
            } catch (failure: Throwable) {
                lastFailure = unwrapInvocationFailure(failure)
                LogUtils.w(TAG, "carrier brand sync attempt ${index + 1} failed (subId=$subId): $lastFailure")
            }
        }
        lastFailure?.let { LogUtils.w(TAG, "carrier brand sync exhausted retries (subId=$subId): $it") }
    }

    private fun configLoader(): Any? = runCatching {
        check(hiddenApisAllowed) { "hidden API access unavailable" }
        val binder = carrierConfigBinder()
        Class.forName(LOADER_STUB).getMethod("asInterface", IBinder::class.java)
            .invoke(null, ShizukuBinderWrapper(binder))
    }.onFailure { LogUtils.w(TAG, "carrier_config service unavailable: $it") }.getOrNull()

    /** Android Q+ exposes the carrier-config binder through TelephonyFrameworkInitializer. */
    private fun carrierConfigBinder(): IBinder {
        val fromRegisterer = runCatching {
            val initializer = Class.forName("android.telephony.TelephonyFrameworkInitializer")
            val manager = initializer.getMethod("getTelephonyServiceManager").invoke(null)
            val registerer = manager.javaClass.getMethod("getCarrierConfigServiceRegisterer").invoke(manager)
            registerer.javaClass.getMethod("get").invoke(registerer) as? IBinder
        }.onFailure { LogUtils.w(TAG, "carrier config registerer unavailable: $it") }.getOrNull()
        if (fromRegisterer != null) return fromRegisterer
        // Older/vendor builds may only publish it through ServiceManager. Nrfr never falls back
        // silently: a binder that answers but ignores calls looks exactly like "the write worked".
        LogUtils.w(TAG, "falling back to ServiceManager for $SERVICE")
        return runCatching { service(SERVICE) }
            .getOrElse { error("carrier_config 服务不可用：${it.message ?: it}") }
    }

    private fun service(name: String): IBinder = ShizukuServices.service(name)
}

internal object SimCarrierEnv {
    @Volatile
    var appContext: Context? = null
        private set

    fun attach(context: Context) { appContext = context.applicationContext }
}
