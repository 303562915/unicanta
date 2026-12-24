package io.github.samolego.canta.data.community

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * 边缘实时通道：`wss://<edge>/api/v1/chat/socket?conversation=N`。
 *
 * 协议比 Supabase 那套裸得多：连上之后服务端先发一条 `{"type":"ready"}`，之后每次有新消息发
 * `{"type":"message","id":123}`。**没有正文** —— 变化本身仍由页面拿 token 去 `messages_after` 拉。
 *
 * 鉴权在握手时用请求头带 token（Ktor 的 WebSocket 客户端能加头，浏览器那边不行，所以服务端也
 * 允许 `?token=`，这条客户端只用头）。
 *
 * 失败不吵：跟 [ChatRealtimeHub] 同一套——连不上、没回 ready、引擎缺失，都只把 flow 结束掉，
 * 页面自带的轮询兜底。
 */
class ChatEdgeLiveSource(
    /** 边缘 REST 入口，形如 `https://unicanta-edge.pages.dev`；换成 wss 用。 */
    baseUrl: String = EDGE_API_BASE_URL,
    private val token: suspend () -> String = { "" },
) : ChatLiveSource {

    private val socketBase: String = baseUrl.trim().trimEnd('/')
        .replaceFirst("https://", "wss://")
        .replaceFirst("http://", "ws://") + "/api/v1/chat/socket"

    private val client: HttpClient? by lazy {
        runCatching {
            HttpClient {
                install(WebSockets)
                install(HttpTimeout) { connectTimeoutMillis = ConnectTimeoutMs }
            }
        }.getOrNull()
    }

    override fun updates(conversationId: Long): Flow<ChatLiveEvent> = channelFlow {
        val socket = client ?: return@channelFlow
        var attempt = 0
        var everJoined = false
        while (isActive && attempt <= MaxAttempts) {
            var joined = false
            val proof = runCatching { token() }.getOrDefault("").trim()
            runCatching {
                socket.webSocket(
                    urlString = "$socketBase?conversation=$conversationId",
                    request = {
                        if (proof.isNotEmpty()) {
                            header(HttpHeaders.Authorization, "Bearer $proof")
                            header("X-Canta-Token", proof)
                        }
                    },
                ) {
                    val heart = launch {
                        while (isActive) {
                            delay(HeartbeatMs)
                            if (runCatching { send(Frame.Text("""{"type":"ping"}""")) }.isFailure) break
                        }
                    }
                    // 服务端连上就发 ready；迟迟没有就当没连上，关掉让外层退避重试。
                    val guard = launch {
                        delay(JoinTimeoutMs)
                        if (!joined) runCatching { close(CloseReason(CloseReason.Codes.NORMAL, "ready timeout")) }
                    }
                    try {
                        for (frame in incoming) {
                            val text = (frame as? Frame.Text)?.readText() ?: continue
                            val kind = eventTypeOf(text)
                            when (kind) {
                                "ready" -> {
                                    joined = true
                                    everJoined = true
                                    attempt = 0
                                    this@channelFlow.send(ChatLiveEvent.Joined)
                                }
                                "message" -> this@channelFlow.send(ChatLiveEvent.Changed(messageIdOf(text)))
                                // pong / 未知类型：心跳回执当噪音，不触发拉取。
                            }
                        }
                    } finally {
                        heart.cancel()
                        guard.cancel()
                    }
                }
            }
            attempt += 1
            // 从没加入过、又连续两次连不上：别再空转，交给轮询。
            if (!joined && !everJoined && attempt >= 2) break
            if (everJoined && attempt > MaxAttempts) break
            delay(backoffMillis(attempt))
        }
    }

    private companion object {
        const val MaxAttempts = 6
        const val HeartbeatMs = 25_000L
        const val ConnectTimeoutMs = 10_000L
        const val JoinTimeoutMs = 10_000L

        fun backoffMillis(attempt: Int): Long {
            val shift = attempt.coerceAtMost(5)
            return minOf(30_000L, 1_000L shl shift)
        }

        fun eventTypeOf(text: String): String =
            runCatching { Json.parseToJsonElement(text).jsonObject["type"]?.jsonPrimitive?.contentOrNull }
                .getOrNull().orEmpty()

        fun messageIdOf(text: String): Long? =
            runCatching { Json.parseToJsonElement(text).jsonObject["id"]?.jsonPrimitive?.longOrNull }
                .getOrNull()
    }
}

/**
 * 先试边缘、连不上再回 Supabase Realtime。
 *
 * 为什么不是简单的「二选一」：服务端闸 `CHAT_ENABLED` 翻之前，聊天数据还在 Supabase，边缘的
 * WebSocket 会回 503；翻之后，Supabase 那边不再有新消息，它的频道会连上但永远安静。所以：
 * 边缘先发 `Joined` 就一直用它；边缘整个 flow 结束都没 `Joined`（被拒 / 超时 / 没引擎），
 * 再交给 Supabase。切流前后都能收到「有新消息」。
 *
 * 注意一旦边缘 `Joined` 过就不再回 Supabase —— 这时候再用旧通道只会白占一条连接。
 */
class ChatLiveBridge(
    private val edge: ChatLiveSource,
    private val supabase: ChatLiveSource,
) : ChatLiveSource {
    override fun updates(conversationId: Long): Flow<ChatLiveEvent> = channelFlow {
        var edgeJoined = false
        edge.updates(conversationId).collect { event ->
            if (event is ChatLiveEvent.Joined) edgeJoined = true
            send(event)
        }
        if (!edgeJoined) {
            supabase.updates(conversationId).collect { send(it) }
        }
    }
}

/** 消息列表实时通道的事件：只说哪个会话有变化，正文仍由 `conversations_for` 带身份去读。 */
sealed interface ChatListLiveEvent {
    /** 服务端确认已加入列表频道。 */
    object Joined : ChatListLiveEvent
    /** [conversationId] 有新消息或原地改写，列表该重拉一轮。 */
    data class Changed(val conversationId: Long) : ChatListLiveEvent
}

/** 谁在告诉消息列表「哪个会话有新动静」。 */
fun interface ChatListLiveSource {
    fun updates(): Flow<ChatListLiveEvent>
}

/**
 * 消息列表的实时通道：`wss://<edge>/api/v1/chat/socket?list=1`。
 *
 * 一个用户只开一条连接；服务端按 `conversation_members` 过滤，只推他所在会话的
 * `{type:"message", conversation_id, id}`。没有正文，列表收到后自己增量拉 `conversations_for`。
 *
 * 连不上 / 没回 ready / 引擎缺失都只结束 flow，页面照旧靠 60 秒轮询兜底。
 */
class ChatEdgeListSource(
    baseUrl: String = EDGE_API_BASE_URL,
    private val token: suspend () -> String = { "" },
) : ChatListLiveSource {

    private val socketBase: String = baseUrl.trim().trimEnd('/')
        .replaceFirst("https://", "wss://")
        .replaceFirst("http://", "ws://") + "/api/v1/chat/socket?list=1"

    private val client: HttpClient? by lazy {
        runCatching {
            HttpClient {
                install(WebSockets)
                install(HttpTimeout) { connectTimeoutMillis = ConnectTimeoutMs }
            }
        }.getOrNull()
    }

    override fun updates(): Flow<ChatListLiveEvent> = channelFlow {
        val socket = client ?: return@channelFlow
        var attempt = 0
        var everJoined = false
        while (isActive && attempt <= MaxAttempts) {
            var joined = false
            val proof = runCatching { token() }.getOrDefault("").trim()
            runCatching {
                socket.webSocket(
                    urlString = socketBase,
                    request = {
                        if (proof.isNotEmpty()) {
                            header(HttpHeaders.Authorization, "Bearer $proof")
                            header("X-Canta-Token", proof)
                        }
                    },
                ) {
                    val heart = launch {
                        while (isActive) {
                            delay(HeartbeatMs)
                            if (runCatching { send(Frame.Text("""{"type":"ping"}""")) }.isFailure) break
                        }
                    }
                    val guard = launch {
                        delay(JoinTimeoutMs)
                        if (!joined) runCatching { close(CloseReason(CloseReason.Codes.NORMAL, "ready timeout")) }
                    }
                    try {
                        for (frame in incoming) {
                            val text = (frame as? Frame.Text)?.readText() ?: continue
                            when (eventTypeOf(text)) {
                                "ready" -> {
                                    joined = true
                                    everJoined = true
                                    attempt = 0
                                    this@channelFlow.send(ChatListLiveEvent.Joined)
                                }
                                "message" -> {
                                    val conversationId = conversationIdOf(text)
                                    if (conversationId != null && conversationId > 0L) {
                                        this@channelFlow.send(ChatListLiveEvent.Changed(conversationId))
                                    }
                                }
                            }
                        }
                    } finally {
                        heart.cancel()
                        guard.cancel()
                    }
                }
            }
            attempt += 1
            if (!joined && !everJoined && attempt >= 2) break
            if (everJoined && attempt > MaxAttempts) break
            delay(backoffMillis(attempt))
        }
    }

    private companion object {
        const val MaxAttempts = 6
        const val HeartbeatMs = 25_000L
        const val ConnectTimeoutMs = 10_000L
        const val JoinTimeoutMs = 10_000L

        fun backoffMillis(attempt: Int): Long {
            val shift = attempt.coerceAtMost(5)
            return minOf(30_000L, 1_000L shl shift)
        }

        fun eventTypeOf(text: String): String =
            runCatching { Json.parseToJsonElement(text).jsonObject["type"]?.jsonPrimitive?.contentOrNull }
                .getOrNull().orEmpty()

        fun conversationIdOf(text: String): Long? =
            runCatching { Json.parseToJsonElement(text).jsonObject["conversation_id"]?.jsonPrimitive?.longOrNull }
                .getOrNull()
    }
}
