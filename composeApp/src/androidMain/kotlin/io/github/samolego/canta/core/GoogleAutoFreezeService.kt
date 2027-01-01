package io.github.samolego.canta.core

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import io.github.samolego.canta.data.app.googleServiceApps
import io.github.samolego.canta.util.LogUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * 锁屏后自动冻结「Google 服务」那一组。
 *
 * 为什么是前台服务：`ACTION_SCREEN_OFF` 是隐式广播，Android 8 起静态注册收不到，只能在活着的
 * 进程里动态注册——Hail 的 `AutoFreezeService` 也是这么做的（它借了通知监听权限，这里用普通
 * 前台服务）。通知压到最低重要性，只当"它还在跑"的凭据。
 *
 * 只冻不解：锁屏 -> 整组 suspend；恢复交给快捷开关或冻结池。这样锁屏前手动解冻过的包不会在
 * 解锁一瞬被另一套逻辑又冻回去。只碰 [googleServiceApps]，别的包不在它范围里。
 */
class GoogleAutoFreezeService : Service() {

    private companion object {
        const val CHANNEL_ID = "google-auto-freeze"
        const val NOTIFICATION_ID = 0xCA47A
        const val CHANNEL_NAME = "Google 服务自动冻结"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) freezeGoogle()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private var foregroundStarted = false

    override fun onCreate() {
        super.onCreate()
        foregroundStarted = startForegroundCompat()
        if (!foregroundStarted) {
            stopSelf()
            return
        }
        registerReceiver(screenReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int =
        if (foregroundStarted) START_STICKY else START_NOT_STICKY

    override fun onDestroy() {
        if (foregroundStarted) {
            runCatching { unregisterReceiver(screenReceiver) }
            stopForegroundCompat()
        }
        scope.cancel()
        super.onDestroy()
    }

    /** 冻结整组 Google 服务；通道不支持暂停（root/ADB）时什么都不做，开关本身会提示。 */
    private fun freezeGoogle() {
        scope.launch {
            val handler = handler()
            if (!handler.supportsSuspending) return@launch
            val packages = googleServiceApps.map { it.packageName }.filter { pkg ->
                runCatching { packageManager.getPackageInfo(pkg, 0) }.isSuccess
            }
            if (packages.isEmpty()) return@launch
            handler.setSuspendedApps(packages, suspended = true).collect { /* 结果只看最终状态 */ }
        }
    }

    /**
     * 只走 Shizuku 与 Dhizuku：root 通道本来就没有暂停位，把它放进链里只会在锁屏时多问一次 su。
     */
    private fun handler(): CantaHandler {
        val runtime = AndroidCantaHandler(this)
        return PrivilegeChain(
            root = null,
            shizuku = runtime,
            packageManager = packageManager,
            dhizuku = DhizukuCantaHandler(this, runtime),
        )
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            CHANNEL_NAME,
            NotificationManager.IMPORTANCE_MIN,
        )
        manager.createNotificationChannel(channel)
    }

    private fun startForegroundCompat(): Boolean = try {
        createChannel()
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle(CHANNEL_NAME)
            .setContentText("锁屏后会自动冻结 Google 服务")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        true
    } catch (error: RuntimeException) {
        // Keep the API 31-only exception isolated so API 28-30 never load its class.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !ForegroundStartFailure.isStartNotAllowed(error)) {
            throw error
        }
        // Android 12+ may revoke foreground eligibility between the request and onCreate.
        LogUtils.w("GoogleAutoFreezeService", "系统拒绝启动前台服务：${error.message}")
        false
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private object ForegroundStartFailure {
        fun isStartNotAllowed(error: RuntimeException): Boolean =
            error is android.app.ForegroundServiceStartNotAllowedException
    }

    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }
}
