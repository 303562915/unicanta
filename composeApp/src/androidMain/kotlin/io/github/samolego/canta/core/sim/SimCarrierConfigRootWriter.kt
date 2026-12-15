package io.github.samolego.canta.core.sim

import android.content.Context
import android.os.Looper
import android.os.PersistableBundle
import android.telephony.CarrierConfigManager
import org.lsposed.hiddenapibypass.HiddenApiBypass

/**
 * Runs under `app_process` as uid 0, launched by [SimCarrierConfig] through `su`.
 *
 * Android 13+ refuses `ICarrierConfigLoader.overrideConfig` when the caller is the shell uid
 * ("overrideConfig cannot be invoked by shell"), and an ordinary app uid lacks
 * `MODIFY_PHONE_STATE`. Root is the only identity left that satisfies both checks, so the write
 * has to happen in a process that is neither shell nor the app.
 */
object SimCarrierConfigRootWriter {

    private const val KEY_COUNTRY_ISO = "sim_country_iso_override_string"
    private const val KEY_NAME_OVERRIDE = "carrier_name_override_bool"
    private const val KEY_NAME = "carrier_name_string"
    private const val KEY_FORCE_HOME_NETWORK = "force_home_network_bool"

    @JvmStatic
    fun main(args: Array<String>) {
        try {
            runCatching { HiddenApiBypass.addHiddenApiExemptions("L", "I") }
            Looper.prepareMainLooper()

            val subId = args.getOrNull(0)?.toIntOrNull() ?: error("缺少 subId")
            val country = args.getOrNull(1)?.takeIf { it != "-" }
            val carrier = args.getOrNull(2)?.takeIf { it != "-" }
            val bundle = if (country == null && carrier == null) null else PersistableBundle().apply {
                country?.takeIf { it.length == 2 }?.let { putString(KEY_COUNTRY_ISO, it.lowercase()) }
                carrier?.takeIf { it.isNotBlank() }?.let {
                    putBoolean(KEY_NAME_OVERRIDE, true)
                    putString(KEY_NAME, it)
                    putBoolean(KEY_FORCE_HOME_NETWORK, true)
                }
            }

            val context = systemContext()
            val manager = context.getSystemService(CarrierConfigManager::class.java)
                ?: error("CarrierConfigManager unavailable")
            val method = manager.javaClass.methods.firstOrNull {
                it.name == "overrideConfig" &&
                    it.parameterTypes.size == 3 &&
                    it.parameterTypes[0] == Int::class.javaPrimitiveType &&
                    it.parameterTypes[1] == PersistableBundle::class.java &&
                    it.parameterTypes[2] == Boolean::class.javaPrimitiveType
            } ?: error("overrideConfig(int, PersistableBundle, boolean) unavailable")
            method.invoke(manager, subId, bundle, false)
            println("OK")
        } catch (failure: Throwable) {
            val cause = generateSequence(failure) { it.cause }.last()
            System.err.println("ERR ${cause.javaClass.simpleName}: ${cause.message}")
            kotlin.system.exitProcess(2)
        }
    }

    private fun systemContext(): Context {
        val activityThread = Class.forName("android.app.ActivityThread")
        val systemMain = activityThread.getMethod("systemMain").invoke(null)
        return activityThread.getMethod("getSystemContext").invoke(systemMain) as Context
    }
}
