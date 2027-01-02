package io.github.a303562915.unicanta

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.samolego.canta.core.ChatNoticeService
import io.github.samolego.canta.util.DeviceIdentity
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * 后台消息提醒（WorkManager 版）。
 *
 * 不用前台服务：Android 会强制给前台服务挂常驻通知（渠道设成 IMPORTANCE_NONE 也会被系统提升），
 * 用户没新消息时不想看到它。这里每 15 分钟（系统允许的最短周期）醒来一次，拉一次会话未读数，
 * 只有未读比上次增加时才弹通知；没有常驻通知，也不需要 FCM。
 *
 * 它只负责「进程被杀掉/长期在后台」的兜底；App 进程还活着时 Compose 里的后台轮询会更快。
 */
class ChatNoticeWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? CantaApplication ?: return Result.success()
        val settings = app.dependencies.settings
        val context = applicationContext

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return Result.success()
        }

        val token = runCatching { DeviceIdentity.ensure(settings) }.getOrDefault("").trim()
        if (token.isEmpty()) return Result.success()
        val muted = runCatching { settings.muteChatNoticesFlow.first() }.getOrDefault(false)
        val conversations = fetchConversations(token) ?: return Result.success()

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        // 基线必须按当前 token 的会话单独算：账号修复或 token 轮换后若沿用旧号的基线，
        // 会把旧号已有的未读当成新消息补弹一遍。
        val session = runCatching {
            MessageDigest.getInstance("SHA-256")
                .digest(token.toByteArray())
                .joinToString("") { byte -> (byte.toInt() and 0xff).toString(16).padStart(2, '0') }
        }.getOrElse { token.hashCode().toString() }
        val previous = runCatching {
            if (prefs.getString(KEY_SESSION, null) != session) null
            else prefs.getString(KEY_BASELINE, null)?.let { JSONObject(it) }
        }.getOrNull()
        val current = JSONObject()
        for (row in conversations) current.put(row.id.toString(), row.unread)

        if (previous != null && !muted && !ChatNoticeService.appVisible) {
            for (row in conversations) {
                if (row.unread <= 0) continue
                val before = previous.optInt(row.id.toString(), 0)
                if (row.unread > before) notify(row)
            }
        }
        prefs.edit()
            .putString(KEY_SESSION, session)
            .putString(KEY_BASELINE, current.toString())
            .apply()
        return Result.success()
    }

    private fun fetchConversations(token: String): List<Row>? {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10_000
                readTimeout = 10_000
                doOutput = true
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            connection.outputStream.use { it.write("""{"fn":"conversations_for"}""".toByteArray()) }
            if (connection.responseCode !in 200..299) null else {
                val text = connection.inputStream.bufferedReader().use { it.readText() }
                val array = JSONArray(text)
                buildList {
                    for (i in 0 until array.length()) {
                        val o = array.optJSONObject(i) ?: continue
                        val id = o.optLong("id", 0L)
                        if (id <= 0L) continue
                        add(
                            Row(
                                id = id,
                                unread = o.optInt("unread", 0),
                                title = o.optString("title", ""),
                                peerName = o.optString("peer_name", ""),
                                lastBody = o.optString("last_body", ""),
                                mentionsMe = o.optBoolean("last_mentions_me", false),
                            ),
                        )
                    }
                }
            }
        } catch (_: Throwable) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun notify(row: Row) {
        val context = applicationContext
        ensureChannel(context)
        val who = row.title.ifBlank { row.peerName }.ifBlank { "新消息" }
        val title = if (row.mentionsMe) "$who @了你" else who
        val body = preview(row.lastBody)
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_CONVERSATION, row.id)
        }
        val pending = PendingIntent.getActivity(
            context,
            row.id.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle(if (row.unread > 1) "$title（${row.unread}）" else title)
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setNumber(row.unread)
            .build()
        val manager = context.getSystemService(NotificationManager::class.java)
        manager?.notify(row.id.toInt(), notification)
    }

    private fun preview(lastBody: String): String {
        val text = lastBody.trim()
        return when {
            text.isEmpty() -> "你有一条新消息"
            text.startsWith("{") && (text.contains("\"k\"") || text.contains("\"o\"")) -> "[卡片]"
            text.startsWith("/") && !text.contains(' ') -> "[图片]"
            (text.startsWith("https://") || text.startsWith("http://")) &&
                text.contains("/file/") && !text.contains(' ') -> "[图片]"
            text.length > 120 -> text.take(117) + "…"
            else -> text
        }
    }

    private data class Row(
        val id: Long,
        val unread: Int,
        val title: String,
        val peerName: String,
        val lastBody: String,
        val mentionsMe: Boolean,
    )

    companion object {
        private const val NAME = "chat_notice_worker"
        private const val PREFS_NAME = "chat_notice_worker"
        private const val KEY_SESSION = "session"
        private const val KEY_BASELINE = "baseline"
        private const val CHANNEL_ID = "chat"
        private const val CHANNEL_NAME = "消息"
        private const val EXTRA_CONVERSATION = "io.github.samolego.canta.extra.CHAT_CONVERSATION"
        private const val ENDPOINT = "https://unicanta-edge.pages.dev/api/v1/chat"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<ChatNoticeWorker>(15, TimeUnit.MINUTES).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }

        private fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) != null) return
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_DEFAULT).apply {
                    setShowBadge(true)
                },
            )
        }
    }
}
