package io.github.samolego.canta.core.sim

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.os.IBinder
import android.os.PersistableBundle
import org.lsposed.hiddenapibypass.HiddenApiBypass
import rikka.shizuku.ShizukuBinderWrapper
import java.lang.reflect.InvocationTargetException

/**
 * Starts [SimCarrierConfigInstrumentation] as the shell user, ported from Nrfr's
 * `PrivilegedCarrierConfigRunner`. Used only after the direct and delegated override routes ran
 * without the framework publishing the new value.
 */
internal object SimCarrierConfigRunner {

    init {
        runCatching { HiddenApiBypass.addHiddenApiExemptions("L", "I") }
    }

    fun overrideConfig(context: Context, subId: Int, bundle: PersistableBundle?): Boolean =
        runCatching {
            startInstrumentation(context, subId, bundle)
            true
        }.getOrDefault(false)

    private fun startInstrumentation(context: Context, subId: Int, bundle: PersistableBundle?) {
        val arguments = Bundle().apply {
            putInt(SimCarrierConfigInstrumentation.ARG_SUB_ID, subId)
            putBoolean(SimCarrierConfigInstrumentation.ARG_RESET, bundle == null)
            if (bundle != null) putParcelable(SimCarrierConfigInstrumentation.ARG_CONFIG, bundle)
        }

        val activityBinder = Class.forName("android.os.ServiceManager")
            .getMethod("getService", String::class.java)
            .invoke(null, Context.ACTIVITY_SERVICE) as IBinder
        val activityManager = Class.forName("android.app.IActivityManager\$Stub")
            .getMethod("asInterface", IBinder::class.java)
            .invoke(null, ShizukuBinderWrapper(activityBinder))

        val component = ComponentName(context, SimCarrierConfigInstrumentation::class.java)
        val flags = ActivityManager::class.java
            .getField("INSTR_FLAG_DISABLE_HIDDEN_API_CHECKS").getInt(null) or
            ActivityManager::class.java.getField("INSTR_FLAG_NO_RESTART").getInt(null)

        val watcherClass = Class.forName("android.app.IInstrumentationWatcher")
        val connectionClass = Class.forName("android.app.IUiAutomationConnection")
        val uiAutomationConnection = Class.forName("android.app.UiAutomationConnection")
            .getConstructor()
            .newInstance()

        val method = activityManager.javaClass.getMethod(
            "startInstrumentation",
            ComponentName::class.java,
            String::class.java,
            Int::class.javaPrimitiveType,
            Bundle::class.java,
            watcherClass,
            connectionClass,
            Int::class.javaPrimitiveType,
            String::class.java,
        )
        try {
            method.invoke(activityManager, component, null, flags, arguments, null, uiAutomationConnection, 0, null)
        } catch (failure: InvocationTargetException) {
            throw failure.targetException ?: failure
        }
    }
}
