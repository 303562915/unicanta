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
import io.github.samolego.canta.data.community.ChatEdgeListSource
import io.github.samolego.canta.data.community.ChatListLiveEvent
import io.github.samolego.canta.data.community.Conversation
import io.github.samolego.canta.data.community.SocialRepository
import io.github.samolego.canta.util.LogUtils
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.websocket.WebSockets
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 后台消息提醒：一个前台服务，保持一条全局聊天列表 WebSocket + 60 秒兜底轮询。
 *
 * 为什么需要它：聊天通知以前靠 Compose 里的协程轮询，只在进程活着时有效；Android / HyperOS
 * 退到后台后会很快冻结或回收进程，于是「开了通知但收不到」。前台服务把进程保活，并通过
 * `/api/v1/chat/socket?list=1` 收到新消息事件后再拉一次 `conversations_for`，用未读数增量弹通知。
 *
 * 它只负责「后台」：app 在前台时 [appVisible] 为 true，不弹系统通知，由聊天页自己显示。
 */
class ChatNoticeService : Service() {

    companion object {
        const val TAG = "ChatNotice"
        const val CHANNEL_ID = "chat-service-v2"
        const val OLD_CHANNEL_ID = "chat-service"
        const val CHANNEL_NAME = "后台消息提醒"
        const val NOTIFICATION_ID = 0xCA49
        const val EXTRA_OWNER = "io.github.samolego.canta.extra.CHAT_OWNER"
        const val EXTRA_TOKEN = "io.github.samolego.canta.extra.CHAT_TOKEN"
        const val FALLBACK_POLL_MS = 60_000L
        const val RECONNECT_MS = 5_000L

        /** app 在前台时不要弹通知：Compose 页面自己会显示未读。进程内共享即可。 */
        @Volatile
        var appVisible: Boolean = false

        fun start(context: Context, owner: String, token: String) {
            if (owner.isBlank() || token.isBlank()) return
            val intent = Intent(context, ChatNoticeService::class.java).apply {
                putExtra(EXTRA_OWNER, owner)
                putExtra(EXTRA_TOKEN, token)
            }
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, ChatNoticeService::class.java)) }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private var owner = ""
    private var token = ""

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        runCatching { createChannel() }.onFailure {
            LogUtils.w(TAG, "创建通知渠道失败：${it.message}")
        }
        runCatching { startForegroundCompat() }.onFailure {
            LogUtils.w(TAG, "启动前台通知失败：${it.message}")
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nextOwner = intent?.getStringExtra(EXTRA_OWNER).orEmpty()
        val nextToken = intent?.getStringExtra(EXTRA_TOKEN).orEmpty()
        if (nextOwner.isNotBlank()) owner = nextOwner
        if (nextToken.isNotBlank()) token = nextToken
        if (owner.isBlank() || token.isBlank()) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (job == null || job?.isActive != true) {
            job = scope.launch { runLoop() }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        stopForegroundCompat()
        super.onDestroy()
    }

    private suspend fun runLoop() {
        val client = HttpClient(OkHttp) {
            install(WebSockets)
            install(HttpTimeout) { connectTimeoutMillis = 10_000L }
        }
        try {
            val repository = SocialRepository(client, identityToken = { token })
            val notifier = ChatNotifier(this)
            var baseline = readUnread(repository)
            // 兜底：WebSocket 被网络切换打断时，最多一分钟也能补上；正常路径是下面那条推送。
            coroutineScope {
                launch {
                    while (isActive) {
                        delay(FALLBACK_POLL_MS)
                        baseline = checkAndNotify(repository, baseline, notifier)
                    }
                }
                val live = ChatEdgeListSource(token = { token })
                while (isActive) {
                    try {
                        live.updates().collect { event ->
                            if (event is ChatListLiveEvent.Changed) {
                                baseline = checkAndNotify(repository, baseline, notifier)
                            }
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Throwable) {
                        LogUtils.w(TAG, "列表实时通道断开：${error.message}")
                    }
                    delay(RECONNECT_MS)
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            LogUtils.w(TAG, "后台消息服务退出：${error.message}")
        } finally {
            client.close()
        }
    }

    private suspend fun readUnread(repository: SocialRepository): Map<Long, Int>? =
        repository.conversationsFor(owner)?.associate { it.id to it.unread }

    /**
     * 拉一次会话列表并与上一轮未读数比较：只有数字上涨的会话才弹。
     *
     * 第一轮 [before] 为 null，只记基线不弹——服务刚启动时把历史未读补成一屏通知，比不提醒更糟。
     */
    private suspend fun checkAndNotify(
        repository: SocialRepository,
        before: Map<Long, Int>?,
        notifier: ChatNotifier,
    ): Map<Long, Int>? {
        val conversations = repository.conversationsFor(owner) ?: return before
        val after = conversations.associate { it.id to it.unread }
        if (before != null && !appVisible && notifier.canPost()) {
            for (conversation in conversations) {
                if (conversation.unread <= (before[conversation.id] ?: 0)) continue
                val who = conversation.title.ifBlank { conversation.peerName }.ifBlank { "新消息" }
                val title = if (conversation.lastMentionsMe) "$who @了你" else who
                notifier.notify(
                    conversationId = conversation.id,
                    title = title,
                    body = noticeBody(conversation),
                    unread = conversation.unread,
                )
            }
        }
        return after
    }

    private fun noticeBody(conversation: Conversation): String {
        val text = conversation.lastBody.trim()
        if (text.isEmpty()) return "你有一条新消息"
        if (text.startsWith("{") && (text.contains("\"k\"") || text.contains("\"o\""))) return "[卡片]"
        if (text.startsWith("/") && !text.contains(' ')) return "[图片]"
        val looksLikeImage = (text.startsWith("https://") || text.startsWith("http://")) &&
            text.contains("/file/") && !text.contains(' ')
        if (looksLikeImage) return "[图片]"
        return if (text.length > 120) text.take(117) + "…" else text
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        // 旧版用 MIN 渠道时已经建过 `chat-service`；Android 不会改已有渠道的 importance，
        // 所以换一个新 id，并顺手删掉旧渠道，保证升级上来的设备也不再显示常驻通知。
        runCatching { manager.deleteNotificationChannel(OLD_CHANNEL_ID) }
        manager.createNotificationChannel(
            // 前台服务必须挂一条通知，但用户要的是“有新消息才提示”：这条保活通知放进
            // IMPORTANCE_NONE 渠道，不进通知栏；新消息提醒走 ChatNotifier 的「消息」渠道。
            NotificationChannel(CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_NONE).apply {
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
            },
        )
    }

    private fun startForegroundCompat() {
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle(CHANNEL_NAME)
            .setContentText("正在后台接收新消息")
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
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
