package io.github.samolego.canta.core

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import io.github.samolego.canta.util.LogUtils

/** Keeps the process foreground while the self-update APK is downloading. */
class UpdateDownloadService : Service() {
    companion object {
        private const val TAG = "UpdateDownloadService"
        private const val CHANNEL_ID = "update-download"
        private const val NOTIFICATION_ID = 0xCA4D
        private const val CHANNEL_NAME = "应用更新下载"

        fun setActive(context: Context, active: Boolean) {
            runCatching {
                val intent = Intent(context, UpdateDownloadService::class.java).apply {
                    action = if (active) ACTION_START else ACTION_STOP
                }
                if (active) {
                    ContextCompat.startForegroundService(context, intent)
                } else {
                    context.stopService(intent)
                }
            }.onFailure { LogUtils.w(TAG, "更新下载前台服务切换失败：${it.message}") }
        }

        private const val ACTION_START = "io.github.samolego.canta.action.UPDATE_DOWNLOAD_START"
        private const val ACTION_STOP = "io.github.samolego.canta.action.UPDATE_DOWNLOAD_STOP"
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        runCatching { startDownloadNotification() }.onFailure {
            LogUtils.w(TAG, "启动更新下载前台服务失败：${it.message}")
            stopSelf()
        }
    }

    private fun startDownloadNotification() {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && manager != null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    CHANNEL_NAME,
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
        }
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(CHANNEL_NAME)
            .setContentText("正在下载更新包")
            .setOngoing(true)
            .setSilent(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}
