package io.github.samolego.canta.core

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.util.Calendar

/** Local-only daily reminder for the optional language-learning mode. */
internal object LearningReminder {
    private const val PREFS = "language_learning_reminder"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_TIME = "time"
    private const val REQUEST_CODE = 0x4c52
    private const val CHANNEL_ID = "language_learning"
    private const val CHANNEL_NAME = "语言学习提醒"
    private const val ALARM_ACTION = "io.github.samolego.canta.action.LEARNING_REMINDER"

    fun schedule(context: Context, enabled: Boolean, time: String) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val safeTime = normalizeTime(time)
        prefs.edit().putBoolean(KEY_ENABLED, enabled).putString(KEY_TIME, safeTime).apply()
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pending = alarmIntent(context)
        alarmManager.cancel(pending)
        if (!enabled) return

        val parts = safeTime.split(':')
        val hour = parts.getOrNull(0)?.toIntOrNull() ?: 20
        val minute = parts.getOrNull(1)?.toIntOrNull() ?: 0
        val trigger = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
            set(Calendar.MINUTE, minute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
        }
        runCatching {
            alarmManager.setInexactRepeating(
                AlarmManager.RTC_WAKEUP,
                trigger.timeInMillis,
                AlarmManager.INTERVAL_DAY,
                pending,
            )
        }
    }

    fun restore(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val enabled = prefs.getBoolean(KEY_ENABLED, false)
        val time = prefs.getString(KEY_TIME, "20:00") ?: "20:00"
        schedule(context, enabled, time)
    }

    fun notifyDue(context: Context) {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val system = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            if (system?.getNotificationChannel(CHANNEL_ID) == null) {
                system?.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_DEFAULT).apply {
                        description = "每日语言学习提醒"
                    },
                )
            }
        }
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val contentIntent = PendingIntent.getActivity(
            context,
            REQUEST_CODE,
            launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentTitle("今天的语言学习还没开始")
            .setContentText("打开 UniCanta，完成今天的一小步。")
            .setContentIntent(contentIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        runCatching { manager.notify(REQUEST_CODE, notification) }
    }

    private fun alarmIntent(context: Context): PendingIntent {
        val intent = Intent(context, LearningReminderReceiver::class.java).setAction(ALARM_ACTION)
        return PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun normalizeTime(time: String): String {
        val parts = time.split(':')
        val hour = parts.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 23) ?: 20
        val minute = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 59) ?: 0
        return "%02d:%02d".format(hour, minute)
    }
}

/** Alarm receiver; explicit intents only. */
class LearningReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == "io.github.samolego.canta.action.LEARNING_REMINDER") {
            LearningReminder.notifyDue(context)
        }
    }
}

/** Re-arms the daily reminder after a reboot; alarms do not survive process restarts by design. */
class LearningReminderBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            "android.intent.action.BOOT_COMPLETED",
            "android.intent.action.TIME_SET",
            "android.intent.action.TIMEZONE_CHANGED",
            "android.intent.action.DATE_CHANGED",
            "android.intent.action.MY_PACKAGE_REPLACED" -> LearningReminder.restore(context)
        }
    }
}
