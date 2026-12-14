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
            HiddenApiBypass.addHiddenApiExemptions("Lcom/android/internal/telephony/", "Landroid/telephony/", "Landroid/app/")
        }.getOrDefault(false)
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
            overrideConfig(loader, subId, bundle)
            awaitConfigApplied(loader, subId, bundle)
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
            overrideConfig(loader, subId, null)
            awaitConfigApplied(loader, subId, null)
            clearSavedOverride(subId)
            scheduleCarrierNameSync(subId, null)
        }.fold({ SimWrite.Ok }, { failure ->
            LogUtils.w(TAG, "overrideConfig($subId, null) failed: $failure")
            SimWrite.Refused(failure.message ?: failure.toString())
        })
    }

    actual suspend fun requestAccess(): Boolean = suspendCancellableCoroutine { continuation ->
        ShizukuPermission.requestShizukuPermission { result ->
            if (continuation.isActive) continuation.resume(result == PackageManager.PERMISSION_GRANTED)
        }
    }

    private suspend fun loadSlots(): SimSlots {
        val loader = configLoader() ?: return SimSlots.Blocked(SimBlock.READ_FAILED)
        restoreSavedOverridesIfNeeded(loader)
        val telephony = telephony()
        val present = SLOTS.filter { slot ->
            runCatching { telephony?.getSimState(slot) }.getOrNull() != TelephonyManager.SIM_STATE_ABSENT
        }
        if (present.isEmpty()) return SimSlots.Blocked(SimBlock.NO_SIM)
        val found = present.mapNotNull { slot ->
            val subId = subscriptionIdOf(slot) ?: return@mapNotNull null
            val config = currentConfig(loader, subId)
            SimCardInfo(slot + 1, subId, carrierNameOf(subId), config.mapKeys { (key, _) ->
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
                overrideConfig(loader, subId, bundle)
                awaitConfigApplied(loader, subId, bundle)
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

    private fun currentConfig(loader: Any, subId: Int): Map<String, String> {
        // Nrfr reads the service snapshot as well as the binder bundle: OEM loaders often expose
        // vendor keys only through dumpsys, so keep the complete textual view when available.
        val dump = dumpsysConfig(subId)
        if (dump.isNotEmpty()) return dump.mapKeys { (key, _) ->
            when (key) {
                KEY_COUNTRY_ISO -> "国家码"
                KEY_NAME -> "运营商名称"
                else -> key
            }
        }
        val bundle = readConfig(loader, subId) ?: return emptyMap()
        return buildMap {
            bundle.getString(KEY_COUNTRY_ISO)?.let { put("国家码", it) }
            if (bundle.getBoolean(KEY_NAME_OVERRIDE, false)) bundle.getString(KEY_NAME)?.let { put("运营商名称", it) }
        }
    }

    private suspend fun awaitConfigApplied(loader: Any, subId: Int, expected: PersistableBundle?) {
        val expectedCountry = expected?.getString(KEY_COUNTRY_ISO)
        val expectedName = expected?.getString(KEY_NAME)
        repeat(6) { attempt ->
            val bundle = readConfig(loader, subId)
            val matches = if (expected == null) {
                bundle == null || (!bundle.getBoolean(KEY_NAME_OVERRIDE, false) && bundle.getString(KEY_NAME).isNullOrBlank())
            } else {
                (expectedCountry == null || bundle?.getString(KEY_COUNTRY_ISO) == expectedCountry) &&
                    (expectedName == null || bundle?.getString(KEY_NAME) == expectedName)
            }
            if (matches) return
            if (attempt < 5) delay(250L)
        }
        throw IllegalStateException("carrier_config did not report the requested value")
    }

    private fun dumpsysConfig(subId: Int): Map<String, String> {
        val context = appContext ?: return emptyMap()
        val shell = ShizukuShell.shared(context)
        // The command is deliberately narrow: no private OEM API, and output is only used for
        // displaying/synchronizing the active subId snapshot.
        val result = kotlinx.coroutines.runBlocking(Dispatchers.IO) {
            shell.run("dumpsys carrier_config", timeoutMs = 8_000L)
        }
        if (!result.ok) return emptyMap()
        val section = result.output.substringAfter("subId=$subId", result.output)
            .substringBefore("subId=", result.output)
        val map = linkedMapOf<String, String>()
        section.lineSequence().forEach { raw ->
            val line = raw.trim().removePrefix("-").trim()
            val match = Regex("^([A-Za-z0-9_.-]+)\\s*[=:]\\s*(.+)$").find(line) ?: return@forEach
            val key = match.groupValues[1]
            val value = match.groupValues[2].trim().trimEnd(',')
            if (value.isNotEmpty() && value != "null") map[key] = value
        }
        return map
    }

    private fun readConfig(loader: Any, subId: Int): PersistableBundle? {
        val klass = loader.javaClass
        val callingPackage = appContext?.packageName.orEmpty()
        return listOf<() -> Any?>(
            { klass.getMethod("getConfigForSubId", Int::class.javaPrimitiveType, String::class.java).invoke(loader, subId, callingPackage) },
            { klass.getMethod("getConfigForSubId", Int::class.javaPrimitiveType).invoke(loader, subId) },
        ).firstNotNullOfOrNull { attempt -> runCatching { attempt() as? PersistableBundle }.getOrNull() }
    }

    private fun carrierNameOf(subId: Int): String {
        val manager = telephony() ?: return ""
        return runCatching { manager.createForSubscriptionId(subId).networkOperatorName }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: runCatching { manager.networkOperatorName }.getOrDefault("")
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
            .exceptionOrNull()?.let { failures += "direct temporary" to unwrapInvocationFailure(it) }
            ?: return

        runCatching {
            withShellPermissionIdentity {
                invokePlatformOverride(subId, bundle, persistent = false)
            }
        }.exceptionOrNull()?.let { failures += "delegated temporary" to unwrapInvocationFailure(it) }
            ?: return

        runCatching {
            withShellPermissionIdentity {
                invokePlatformOverride(subId, bundle, persistent = true)
            }
        }.exceptionOrNull()?.let { failures += "delegated persistent" to unwrapInvocationFailure(it) }
            ?: return

        val details = failures.joinToString("; ") { (route, failure) -> "$route=${failure.message}" }
        throw IllegalStateException("CarrierConfig override failed: $details", failures.last().second)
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

    private fun invokeReflectively(method: java.lang.reflect.Method, receiver: Any, vararg args: Any?) {
        try {
            method.invoke(receiver, *args)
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
        // AOSP/Android 16 compatibility: sync via ITelephony; null explicitly clears stale SPN/brand.
        runCatching {
            val binder = service("phone")
            val stub = Class.forName("com.android.internal.telephony.ITelephony\$Stub")
            val telephony = stub.getMethod("asInterface", IBinder::class.java).invoke(null, binder)
            val methods = Class.forName("com.android.internal.telephony.ITelephony").methods
            val set = methods.firstOrNull { method ->
                method.name == "setOperatorBrandOverride" && method.parameterTypes.size == 2 &&
                    method.parameterTypes[0] == Int::class.javaPrimitiveType &&
                    method.parameterTypes[1] == String::class.java
            } ?: error("ITelephony.setOperatorBrandOverride unavailable")
            val applied = set.invoke(telephony, subId, name) as? Boolean ?: false
            check(applied) { "ITelephony.setOperatorBrandOverride rejected the update" }
        }.onFailure { LogUtils.w(TAG, "carrier brand sync failed (subId=$subId): $it") }
    }

    private fun configLoader(): Any? = runCatching {
        check(hiddenApisAllowed) { "hidden API access unavailable" }
        val binder = service(SERVICE)
        Class.forName(LOADER_STUB).getMethod("asInterface", IBinder::class.java).invoke(null, binder)
    }.onFailure { LogUtils.w(TAG, "carrier_config service unavailable: $it") }.getOrNull()

    private fun service(name: String): IBinder = ShizukuServices.service(name)
}

internal object SimCarrierEnv {
    @Volatile
    var appContext: Context? = null
        private set

    fun attach(context: Context) { appContext = context.applicationContext }
}
