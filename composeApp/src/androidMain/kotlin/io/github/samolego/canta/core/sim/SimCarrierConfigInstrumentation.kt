package io.github.samolego.canta.core.sim

import android.app.Instrumentation
import android.content.Context
import android.os.Bundle
import android.os.IBinder
import android.os.PersistableBundle
import android.os.Process
import android.telephony.CarrierConfigManager
import org.lsposed.hiddenapibypass.HiddenApiBypass
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuBinderWrapper
import java.lang.reflect.InvocationTargetException

/**
 * Last-resort CarrierConfig writer, ported from Nrfr's
 * `PrivilegedCarrierConfigInstrumentation`.
 *
 * Some OEM builds refuse `overrideConfig` for a plain shell-delegated call and only accept it from
 * an instrumentation process that holds the shell permission identity. Running here also keeps the
 * write out of Canta's own process, so a refused write can never look like a successful one.
 */
class SimCarrierConfigInstrumentation : Instrumentation() {

    init {
        runCatching { HiddenApiBypass.addHiddenApiExemptions("L", "I") }
    }

    override fun onCreate(arguments: Bundle) {
        super.onCreate(arguments)

        val subId = arguments.getInt(ARG_SUB_ID, -1)
        if (subId < 0) {
            finish(1, Bundle().apply { putString(ARG_ERROR, "无效的 subId") })
            return
        }
        val reset = arguments.getBoolean(ARG_RESET, false)
        val bundle = if (reset) null else readConfig(arguments)
        if (!reset && bundle == null) {
            finish(1, Bundle().apply { putString(ARG_ERROR, "缺少覆盖配置") })
            return
        }

        Thread({
            var error: Throwable? = null
            try {
                waitForShizukuBinder()
                withShellPermissionIdentity {
                    invokeOverrideConfig(subId, bundle)
                }
            } catch (failure: Throwable) {
                error = failure
            } finally {
                val result = Bundle().apply {
                    error?.let { putString(ARG_ERROR, it.message ?: it.javaClass.simpleName) }
                }
                finish(if (error == null) 0 else 1, result)
            }
        }, "CantaCarrierConfig").start()
    }

    private fun readConfig(arguments: Bundle): PersistableBundle? {
        @Suppress("DEPRECATION")
        return arguments.getParcelable(ARG_CONFIG) as? PersistableBundle
    }

    private fun waitForShizukuBinder(timeoutMs: Long = 8_000L) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (runCatching { Shizuku.pingBinder() }.getOrDefault(false)) return
            Thread.sleep(50L)
        }
        throw IllegalStateException("Shizuku 未就绪")
    }

    private fun withShellPermissionIdentity(block: () -> Unit) {
        val activityBinder = Class.forName("android.os.ServiceManager")
            .getMethod("getService", String::class.java)
            .invoke(null, Context.ACTIVITY_SERVICE) as IBinder
        val activityManager = Class.forName("android.app.IActivityManager\$Stub")
            .getMethod("asInterface", IBinder::class.java)
            .invoke(null, ShizukuBinderWrapper(activityBinder))
        try {
            try {
                activityManager.javaClass
                    .getMethod(
                        "startDelegateShellPermissionIdentity",
                        Int::class.javaPrimitiveType,
                        Array<String>::class.java,
                    )
                    .invoke(activityManager, Process.myUid(), null)
            } catch (failure: InvocationTargetException) {
                throw failure.targetException ?: failure
            }
            block()
        } finally {
            runCatching {
                activityManager.javaClass
                    .getMethod("stopDelegateShellPermissionIdentity")
                    .invoke(activityManager)
            }
        }
    }

    private fun invokeOverrideConfig(subId: Int, bundle: PersistableBundle?) {
        val context = targetContext ?: throw IllegalStateException("targetContext 未就绪")
        val manager = context.getSystemService(CarrierConfigManager::class.java)
            ?: throw IllegalStateException("无法获取 CarrierConfigManager")
        val method = manager.javaClass.methods.firstOrNull {
            it.name == "overrideConfig" &&
                it.parameterTypes.size == 3 &&
                it.parameterTypes[0] == Int::class.javaPrimitiveType &&
                it.parameterTypes[1] == PersistableBundle::class.java &&
                it.parameterTypes[2] == Boolean::class.javaPrimitiveType
        } ?: throw NoSuchMethodException("CarrierConfigManager.overrideConfig(int, PersistableBundle, boolean)")
        try {
            method.invoke(manager, subId, bundle, false)
        } catch (failure: InvocationTargetException) {
            throw failure.targetException ?: failure
        }
    }

    companion object {
        const val ARG_SUB_ID = "sub_id"
        const val ARG_CONFIG = "config"
        const val ARG_RESET = "reset"
        const val ARG_ERROR = "error"
    }
}
