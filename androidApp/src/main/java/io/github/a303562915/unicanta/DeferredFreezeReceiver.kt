package io.github.a303562915.unicanta

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.samolego.canta.core.AndroidCantaHandler
import io.github.samolego.canta.core.CantaHandler
import io.github.samolego.canta.core.DhizukuCantaHandler
import io.github.samolego.canta.packages.OperationResult
import io.github.samolego.canta.util.LogUtils
import kotlinx.coroutines.runBlocking

/**
 * 「N 分钟后冻结」闹钟的接收方：到点了，把 `DeferredFreezeScheduler` 记下的那个包 suspend 掉。
 *
 * 为什么不在 `onReceive` 里直接等结果：`onReceive` 跑在主线程，超过 10 秒系统就判 ANR 并杀进程。
 * 冻结要过一次 Binder（`pm suspend` 或 Dhizuku 的 `setPackagesSuspended`），慢的时候能到几秒，
 * 所以先 `goAsync()` 拿一个可延长的 `PendingResult`，再把活丢到普通线程，做完才 `finish()`。
 *
 * 通道选择沿用下拉磁贴（`GoogleFreezeActionActivity`）的那一套：不看 `CantaApplication.dependencies.handler`
 * ——那个 handler 的 `active` 初始可能是 root，而 root 通道没有暂停位；这里只要 Shizuku，
 * 没有就退 Dhizuku，都没有就不动，只留一行日志。
 */
class DeferredFreezeReceiver : BroadcastReceiver() {

    private companion object {
        const val TAG = "DeferredFreeze"

        /** 与 `DeferredFreezeScheduler.EXTRA_PACKAGE` 一致；两个模块各有一份，改动要同时改。 */
        const val EXTRA_PACKAGE = "pkg"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val packageName = intent.getStringExtra(EXTRA_PACKAGE)?.takeIf { it.isNotBlank() } ?: return
        val appContext = context.applicationContext
        val pending = goAsync()
        Thread({
            try {
                freeze(appContext, packageName)
            } catch (error: Exception) {
                // 接收方抛异常只会换来一条系统堆栈，用户完全看不到；这里吞掉并记日志。
                LogUtils.e(TAG, "could not freeze $packageName", error)
            } finally {
                pending.finish()
            }
        }, "deferred-freeze").start()
    }

    /** 真正执行冻结；每种失败都写日志，不往上抛。 */
    private fun freeze(context: Context, packageName: String) {
        val handler = suspendHandler(context)
        if (handler == null) {
            LogUtils.w(TAG, "no Shizuku/Dhizuku route; $packageName stays unfrozen")
            return
        }
        val results = mutableListOf<OperationResult>()
        runBlocking {
            handler.setSuspendedApps(listOf(packageName), suspended = true).collect { results += it }
        }
        val failed = results.firstOrNull { !it.success }
        if (failed == null) {
            LogUtils.i(TAG, "froze $packageName")
        } else {
            LogUtils.e(TAG, "could not freeze $packageName: ${failed.message.ifBlank { "no detail" }}")
        }
    }

    /** 有 Shizuku 用 Shizuku，否则 Dhizuku；都没有返回 null。 */
    private fun suspendHandler(context: Context): CantaHandler? {
        val runtime = AndroidCantaHandler(context)
        return when {
            runtime.isAuthorized -> runtime
            else -> DhizukuCantaHandler(context, runtime).takeIf { it.isAuthorized }
        }
    }
}
