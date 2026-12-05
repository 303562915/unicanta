package io.github.samolego.canta.core

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import io.github.samolego.canta.util.LogUtils

/**
 * 「N 分钟后冻结」闹钟：把一次 `pm suspend` 推迟到用户选的时刻。
 *
 * 为什么用 `AlarmManager` 而不是协程 `delay`：用户常常是"顺手设一个、然后退出应用"，进程一被
 * 回收，任何活着的协程都跟着没了。闹钟是系统持有的，`setAndAllowWhileIdle` 还能在 Doze 里穿透
 * 一次，时间到了由系统把接收方拉起来，和用户当时有没有开着应用无关。
 *
 * 闹钟只负责"叫醒"，真正的冻结在
 * `io.github.a303562915.unicanta.DeferredFreezeReceiver` 里做——那里才有 `BroadcastReceiver`
 * 那 10 秒的窗可以借 `goAsync()` 延长。
 *
 * 同一个包重复设置会覆盖旧闹钟：requestCode 取 `packageName.hashCode()`，
 * `FLAG_UPDATE_CURRENT` 让新 `PendingIntent` 替换掉还没触发的那份。
 */
object DeferredFreezeScheduler {

    private const val TAG = "DeferredFreeze"

    /** 闹钟 Intent 里带包名的 key；接收方按同一个字符串读（两个模块各有一份，改动要同时改）。 */
    const val EXTRA_PACKAGE = "pkg"

    /**
     * 接收方的全限定名。这里**刻意**用字符串而不是 `DeferredFreezeReceiver::class.java`：
     * 接收方在 `androidApp` 模块，本文件在 `composeApp`，依赖方向是
     * `androidApp -> composeApp`，反过来引用编译不过。显式组件名（同一个 APK 内）在运行期
     * 才解析，效果与直接引用一致，debug 变体（包名带 `.debug` 后缀）也照样命中。
     */
    private const val RECEIVER_CLASS = "io.github.a303562915.unicanta.DeferredFreezeReceiver"

    private const val MINUTE_MS = 60_000L

    /** 把一个包在 [minutes] 分钟后冻结；重复设置同一个包会覆盖旧闹钟。返回是否真的排上了。 */
    fun schedule(context: Context, packageName: String, minutes: Int): Boolean {
        val alarm = context.getSystemService(AlarmManager::class.java)
        if (alarm == null) {
            LogUtils.w(TAG, "no AlarmManager; $packageName stays unfrozen")
            return false
        }
        val triggerAt = System.currentTimeMillis() + minutes.coerceAtLeast(1) * MINUTE_MS
        return try {
            val pi = pendingIntent(context, packageName)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                // 允许在 Doze 里触发一次：冻结不是毫秒级的事，晚几分钟无所谓，但不能永远不触发。
                alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            } else {
                @Suppress("DEPRECATION")
                alarm.set(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            }
            LogUtils.i(TAG, "scheduled $packageName in $minutes min(s)")
            true
        } catch (error: Exception) {
            // 部分 ROM 对"精确闹钟"有额外限制；返回 false，让上层别提示"已安排"。
            LogUtils.e(TAG, "could not schedule $packageName", error)
            false
        }
    }

    /** 撤销还没触发的闹钟；没有设过也安全（取消一个刚建出来的 `PendingIntent`）。 */
    fun cancel(context: Context, packageName: String) {
        val alarm = context.getSystemService(AlarmManager::class.java) ?: return
        try {
            val pi = pendingIntent(context, packageName)
            alarm.cancel(pi)
            pi.cancel()
            LogUtils.i(TAG, "cancelled $packageName")
        } catch (error: Exception) {
            LogUtils.e(TAG, "could not cancel $packageName", error)
        }
    }

    /**
     * 指向接收方的显式广播 Intent。requestCode 用包名哈希，同一个包永远落在同一个槽位上——
     * 这正是"重复设置会覆盖"和 `cancel` 能找回原来那个 `PendingIntent` 的前提。
     */
    private fun pendingIntent(context: Context, packageName: String): PendingIntent {
        val intent = Intent()
            .setClassName(context, RECEIVER_CLASS)
            .putExtra(EXTRA_PACKAGE, packageName)
        return PendingIntent.getBroadcast(
            context,
            packageName.hashCode(),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
