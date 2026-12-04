package io.github.samolego.canta.core.sim

import android.content.Context
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.PersistableBundle
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import io.github.samolego.canta.core.shizuku.ShizukuPermission
import io.github.samolego.canta.core.shizuku.ShizukuServices
import io.github.samolego.canta.util.LogUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.lsposed.hiddenapibypass.HiddenApiBypass
import kotlin.coroutines.resume

/**
 * 真机上的 SIM 国家码 / 运营商名覆盖。
 *
 * 全部走 `carrier_config` 这个系统服务：拿到 `ICarrierConfigLoader` 的 binder，用
 * [ShizukuServices] 包一层（调用以 Shizuku 的 shell/root 身份执行），再按原项目的做法调
 * `getConfigForSubId` / `overrideConfig`。三个键都是 `@hide`，SDK 里没有常量，所以写成字面量。
 *
 * 为什么全程反射：`ICarrierConfigLoader` 是隐藏类，本仓库也没有它的 AIDL 桩。用
 * [HiddenApiBypass] 放开 `Lcom/android/internal/telephony/` 之后，`Stub.asInterface` 与那几个
 * 方法都能反射拿到；不同 Android 版本的签名有增有减（`getConfigForSubId` 多/少 callingPackage、
 * `overrideConfig` 多/少 persistent），所以每个调用都按"新签名优先、旧签名兜底"试一遍。
 */
actual object SimCarrierConfig {

    private const val TAG = "SimCarrierConfig"

    /** `ICarrierConfigLoader` 在 ServiceManager 里登记的名字。 */
    private const val SERVICE = "carrier_config"

    /** 国家码覆盖键（`CarrierConfigManager.KEY_SIM_COUNTRY_ISO_OVERRIDE_STRING`）。 */
    private const val KEY_COUNTRY_ISO = "sim_country_iso_override_string"

    /** 「运营商名是否使用覆盖值」开关（`KEY_CARRIER_NAME_OVERRIDE_BOOL`）。 */
    private const val KEY_NAME_OVERRIDE = "carrier_name_override_bool"

    /** 覆盖用的运营商名（`KEY_CARRIER_NAME_STRING`）。 */
    private const val KEY_NAME = "carrier_name_string"

    /** 隐藏的 AIDL 桩类；运行时用的是框架里那个，不是本 APK 里的。 */
    private const val LOADER_STUB = "com.android.internal.telephony.ICarrierConfigLoader\$Stub"

    /** 手机最多两块卡，和原项目一样只读 0 / 1 两个槽位。 */
    private val SLOTS = listOf(0, 1)

    /** 应用 context 从 [SimCarrierEnv] 拿：要报给框架的 callingPackage 与 TelephonyManager 都用它。 */
    private val appContext: Context? get() = SimCarrierEnv.appContext

    /**
     * 放开隐藏 API 反射。前缀按"整包"给：`ICarrierConfigLoader` 的桩、Proxy 和
     * `SubscriptionManager.getSubId` 都在这两个包里。整个进程只抬一次。
     */
    private val hiddenApisAllowed: Boolean by lazy {
        runCatching {
            HiddenApiBypass.addHiddenApiExemptions(
                "Lcom/android/internal/telephony/",
                "Landroid/telephony/",
            )
        }.getOrDefault(false)
    }

    private fun allowHiddenApis() {
        check(hiddenApisAllowed) { "hidden API restrictions could not be lifted" }
    }

    actual suspend fun slots(): SimSlots = withContext(Dispatchers.IO) {
        when {
            !ShizukuPermission.isRuntimeRunning() && !ShizukuPermission.isSuiRuntime ->
                SimSlots.Blocked(SimBlock.NO_RUNTIME)

            !ShizukuPermission.isCantaAuthorized() ->
                SimSlots.Blocked(SimBlock.NO_PERMISSION)

            else -> loadSlots()
        }
    }

    actual suspend fun apply(subId: Int, countryIso: String?, carrierName: String?): SimWrite =
        withContext(Dispatchers.IO) {
            runCatching { write(subId, countryIso, carrierName) }
                .fold(
                    onSuccess = { SimWrite.Ok },
                    onFailure = { failure ->
                        LogUtils.w(TAG, "overrideConfig($subId) failed: $failure")
                        SimWrite.Refused(failure.message ?: failure.toString())
                    },
                )
        }

    actual suspend fun reset(subId: Int): SimWrite = withContext(Dispatchers.IO) {
        runCatching { overrideConfig(subId, null) }
            .fold(
                onSuccess = { SimWrite.Ok },
                onFailure = { failure ->
                    LogUtils.w(TAG, "overrideConfig($subId, null) failed: $failure")
                    SimWrite.Refused(failure.message ?: failure.toString())
                },
            )
    }

    actual suspend fun requestAccess(): Boolean = suspendCancellableCoroutine { continuation ->
        ShizukuPermission.requestShizukuPermission { result ->
            if (continuation.isActive) {
                continuation.resume(result == PackageManager.PERMISSION_GRANTED)
            }
        }
    }

    // ---- 读 ----

    private fun loadSlots(): SimSlots {
        val loader = configLoader() ?: return SimSlots.Blocked(SimBlock.READ_FAILED)
        val telephony = telephony()
        val present = SLOTS.filter { slot ->
            // SIM_STATE_ABSENT 才是"这一格没卡"；UNKNOWN 在不少 ROM 上也会返回，按有卡处理。
            runCatching { telephony?.getSimState(slot) }
                .getOrNull() != TelephonyManager.SIM_STATE_ABSENT
        }
        if (present.isEmpty()) return SimSlots.Blocked(SimBlock.NO_SIM)

        val found = present.mapNotNull { slot ->
            val subId = subscriptionIdOf(slot) ?: return@mapNotNull null
            val config = currentConfig(loader, subId)
            SimSlot(
                slot = slot + 1,
                subId = subId,
                carrierName = carrierNameOf(subId),
                countryIso = config[KEY_COUNTRY_ISO],
                carrierOverride = config[KEY_NAME],
            )
        }
        // 有卡却一张都没读出来：说明卡在 subId 或配置那一步，不是"没插卡"。
        return if (found.isEmpty()) SimSlots.Blocked(SimBlock.READ_FAILED) else SimSlots.Loaded(found)
    }

    /**
     * 槽位 → subId。`SubscriptionManager.getSubId(int)` 是隐藏静态方法，先反射；
     * 反射被挡住的系统上退到公开接口（要 READ_PHONE_STATE，拿不到就返回 null）。
     */
    private fun subscriptionIdOf(slot: Int): Int? {
        allowHiddenApis()
        val hidden = try {
            @Suppress("UNCHECKED_CAST")
            val ids = SubscriptionManager::class.java
                .getMethod("getSubId", Int::class.javaPrimitiveType)
                .invoke(null, slot) as? IntArray
            ids?.firstOrNull { it > 0 }
        } catch (failure: Throwable) {
            LogUtils.w(TAG, "SubscriptionManager.getSubId($slot) unavailable: $failure")
            null
        }
        if (hidden != null) return hidden
        val context = appContext ?: return null
        return runCatching {
            val manager = context.getSystemService(SubscriptionManager::class.java) ?: return null
            manager.activeSubscriptionInfoList
                ?.firstOrNull { it.simSlotIndex == slot }
                ?.subscriptionId
        }.getOrNull()
    }

    /** 已经写进去的覆盖值；框架直接给整份配置，这里只挑两个键。 */
    private fun currentConfig(loader: Any, subId: Int): Map<String, String> {
        val bundle = readConfig(loader, subId) ?: return emptyMap()
        val result = mutableMapOf<String, String>()
        bundle.getString(KEY_COUNTRY_ISO)?.let { result[KEY_COUNTRY_ISO] = it }
        if (bundle.getBoolean(KEY_NAME_OVERRIDE, false)) {
            bundle.getString(KEY_NAME)?.let { result[KEY_NAME] = it }
        }
        return result
    }

    private fun readConfig(loader: Any, subId: Int): PersistableBundle? {
        val klass = loader.javaClass
        val callingPackage = appContext?.packageName.orEmpty()
        val attempts: List<() -> Any?> = listOf(
            // Android 11+：多一个 callingPackage，框架拿它判权限。
            { klass.getMethod("getConfigForSubId", Int::class.javaPrimitiveType, String::class.java).invoke(loader, subId, callingPackage) },
            { klass.getMethod("getConfigForSubId", Int::class.javaPrimitiveType).invoke(loader, subId) },
        )
        for (attempt in attempts) {
            val bundle = runCatching { attempt() }.getOrNull()
            if (bundle is PersistableBundle) return bundle
        }
        return null
    }

    private fun carrierNameOf(subId: Int): String {
        val telephony = telephony() ?: return ""
        return runCatching { telephony.createForSubscriptionId(subId).networkOperatorName }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: runCatching { telephony.networkOperatorName }.getOrDefault("")
    }

    private fun telephony(): TelephonyManager? =
        appContext?.getSystemService(TelephonyManager::class.java)

    // ---- 写 ----

    private fun write(subId: Int, countryIso: String?, carrierName: String?) {
        val bundle = PersistableBundle()
        // 国家码统一小写：框架里存的就是小写（"cn"），大写写进去不会生效。
        if (!countryIso.isNullOrBlank() && countryIso.length == 2) {
            bundle.putString(KEY_COUNTRY_ISO, countryIso.lowercase())
        }
        if (!carrierName.isNullOrBlank()) {
            bundle.putBoolean(KEY_NAME_OVERRIDE, true)
            bundle.putString(KEY_NAME, carrierName)
        }
        check(!bundle.isEmpty) { "nothing to write" }
        overrideConfig(subId, bundle)
    }

    /**
     * 调 `overrideConfig`。`null` 表示撤掉这份覆盖。
     *
     * persistent = true：写进框架的持久化覆盖文件，重启之后还在；这也是原项目的行为。
     */
    private fun overrideConfig(subId: Int, bundle: PersistableBundle?) {
        val loader = configLoader() ?: error("carrier_config 服务没拿到")
        val klass = loader.javaClass
        val attempts: List<() -> Unit> = listOf(
            { klass.getMethod("overrideConfig", Int::class.javaPrimitiveType, PersistableBundle::class.java, Boolean::class.javaPrimitiveType).invoke(loader, subId, bundle, true) },
            { klass.getMethod("overrideConfig", Int::class.javaPrimitiveType, PersistableBundle::class.java).invoke(loader, subId, bundle) },
        )
        var last: Throwable? = null
        for (attempt in attempts) {
            try {
                attempt()
                return
            } catch (failure: Throwable) {
                last = failure
            }
        }
        throw last ?: IllegalStateException("overrideConfig 没有可用的签名")
    }

    /** `ICarrierConfigLoader` 的 binder，包成 Shizuku 的身份；拿不到就返回 null。 */
    private fun configLoader(): Any? = runCatching {
        allowHiddenApis()
        val binder: IBinder = ShizukuServices.service(SERVICE)
        Class.forName(LOADER_STUB)
            .getMethod("asInterface", IBinder::class.java)
            .invoke(null, binder)
    }.onFailure { failure ->
        LogUtils.w(TAG, "carrier_config service unavailable: $failure")
    }.getOrNull()
}

/**
 * 进程级的应用 context。
 *
 * 单独一个对象、而不是挂在 [SimCarrierConfig] 上：`SimCarrierConfig` 是 `expect object`，多出的成员
 * 只在 Android 侧可见，把"存 context"这种平台细节塞进它只会让人以为公共声明里有这一项。这里由
 * [io.github.samolego.canta.provideAndroidDependencies] 启动时写一次。
 */
internal object SimCarrierEnv {
    @Volatile
    var appContext: Context? = null
        private set

    fun attach(context: Context) {
        appContext = context.applicationContext
    }
}
