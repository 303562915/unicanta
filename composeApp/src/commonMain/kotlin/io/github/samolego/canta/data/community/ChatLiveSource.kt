package io.github.samolego.canta.data.community

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 实时通道报上来的两件事。
 *
 * 分成「加进去了」和「有变化」两种，是因为这两件事的后果完全不同：只有**真的加进了频道**，
 * 页面才敢把兜底轮询放慢；只连上 TCP / 只发出 join 帧都不算——被墙、key 不对、频道被禁的时候，
 * 这三种情况看起来都像"连上了"，旧实现就是在这里把轮询提前调成 10 秒的。
 */
sealed interface ChatLiveEvent {

    /** 服务端回了 `phx_reply` 且 `status` 是 `ok`：从现在起「有人推」这句话才成立。 */
    object Joined : ChatLiveEvent

    /**
     * 这个会话里有人写了东西：新插入，或者原地改写了一条旧行。
     *
     * [id] 是广播 payload 里那条消息的 id，解析不出来是 null。
     */
    data class Changed(val id: Long?) : ChatLiveEvent
}

/**
 * 谁在告诉聊天页「有新消息了」。
 *
 * 只说**有变化**，不说变化本身：正文仍旧由 [SocialRepository.messagesFor] 带着身份去取，所以
 * 推送这一层即使被别人订阅到，也拿不到任何一句话。
 *
 * 做成接口而不是直接写死连接，是因为网页版没有 websocket 引擎：那一侧传 null，页面就照旧轮询。
 */
fun interface ChatLiveSource {
    /**
     * [conversationId] 这个会话的事件流：先一个 [ChatLiveEvent.Joined]，之后每次变化一个
     * [ChatLiveEvent.Changed]。连接断了（或加不进去）就结束，由调用方决定要不要退回轮询。
     *
     * 为什么要这个 id：广播里既有**新插入**的消息（`chat_message_broadcast` 触发器挂在 INSERT 上），
     * 也有**原地改写**的旧行——群聊 AI 的回答就是把「收到，正在分析…」那一行 update 掉，再补一次
     * 广播，id 仍是原来那个。调用方按 id 分两路：比手上最新那条新才走增量，否则整页核对一次。
     */
    fun updates(conversationId: Long): Flow<ChatLiveEvent>
}

/**
 * Supabase Realtime 的裸 websocket 客户端，订阅一条会话的广播频道。
 *
 * 服务端那道闸在 `public.messages` 的 INSERT 触发器上（`realtime.send(..., 'new_message',
 * 'chat:<id>', false)`），payload 里只有消息 id 和会话号，没有正文。这里只认三件事：join 的
 * 回执、`broadcast` 里的 `new_message`、以及明确的拒绝；心跳回执、`system`、presence 都当噪音
 * 丢掉——收到什么就让页面去拉一次，等于把服务端的心跳变成一次全表查询。
 *
 * 失败不吵：连不上、被拒、引擎不存在，都只是把这条 flow 结束掉，聊天页那边还有轮询兜着。
 */
class ChatRealtimeHub(
    /** REST 的 rpc 入口，形如 `https://<ref>.supabase.co/rest/v1/rpc/`；这里只取主机名。 */
    restUrl: String,
    private val apiKey: String,
) : ChatLiveSource {

    private val socketUrl: String = socketUrlOf(restUrl)

    /** 带 apikey 的完整地址：算一次，每次重连都用同一个。 */
    private val connectedUrl: String = "$socketUrl?apikey=$apiKey&vsn=1.0.0"

    /**
     * 一条连接只服务一条会话，所以客户端本身可以留到进程里复用；引擎缺失（网页版）时是 null，
     * 那一刻起这个 hub 就什么也不做。
     *
     * 握手给了 10 秒上限：不设的话弱网下"连不上也一直等"，页面会以为推送还活着（见
     * [ChatLiveEvent.Joined] 那段）。只限连接，不设 request/socket 超时——长连接正常就是永久的，
     * 保活交给心跳。
     */
    private val client: HttpClient? by lazy {
        runCatching {
            HttpClient {
                install(WebSockets)
                install(HttpTimeout) {
                    connectTimeoutMillis = ConnectTimeoutMs
                }
            }
        }.getOrNull()
    }

    override fun updates(conversationId: Long): Flow<ChatLiveEvent> = channelFlow {
        val socket = client ?: return@channelFlow
        var attempt = 0
        // 这一次订阅里有没有成功加入过频道。决定了「连不上」该多快收手：
        // 从没连上 = 引擎缺失 / 被墙 / key 不对，再试也是一句话，两个回合就交给轮询；
        // 连上过又断 = 只是网络抖了一下，值得按退避继续追。
        var everJoined = false
        while (isActive && attempt <= MaxAttempts) {
            var joined = false
            var refused = false
            runCatching {
                socket.webSocket(connectedUrl) {
                    send(Frame.Text(joinFrame(conversationId)))
                    val heart = launch {
                        var ref = 100
                        while (isActive) {
                            delay(HeartbeatMs)
                            if (runCatching { send(Frame.Text(heartbeatFrame(ref++))) }.isFailure) break
                        }
                    }
                    // 加不进去就别耗着：服务端要么明确拒（下面 break），要么根本不回。
                    // 不回的时候关掉它，让外层按「没连上」处理、退回轮询，而不是挂在这里。
                    val joinGuard = launch {
                        delay(JoinTimeoutMs)
                        if (!joined) {
                            runCatching { close(CloseReason(CloseReason.Codes.NORMAL, "join timeout")) }
                        }
                    }
                    try {
                        for (frame in incoming) {
                            val text = (frame as? Frame.Text)?.readText() ?: continue
                            when {
                                isJoinReply(text) -> {
                                    // 只有这一刻才算真的连上：attempt 归零，页面才把轮询放慢。
                                    joined = true
                                    everJoined = true
                                    attempt = 0
                                    this@channelFlow.send(ChatLiveEvent.Joined)
                                }
                                // 被明确拒（key 不对、频道被禁、账号被掐）：重连一百次也是同一个答案。
                                isJoinRefusal(text) -> {
                                    refused = true
                                    break
                                }
                                // 显式指到外层的 channel：session 自己也有 send，写 send(...) 会读着别扭。
                                mentionsNewMessage(text) ->
                                    this@channelFlow.send(ChatLiveEvent.Changed(messageIdOf(text)))
                            }
                        }
                    } finally {
                        heart.cancel()
                        joinGuard.cancel()
                    }
                }
            }
            attempt += 1
            // 服务端明说了不要我们：收手，交给轮询。
            if (refused) break
            // 从没加入过、又连续两次连不上：不要再空转，交给轮询。
            if (!joined && !everJoined && attempt >= 2) break
            // 连上过又断开就用退避接上；一路退到 MaxAttempts 次还不成，也不再纠缠。
            delay(backoffMillis(attempt))
        }
    }

    /**
     * join 帧。**不带 presence**：这条连接从不发 presence 操作，挂上 `presence.key` 只会让服务端
     * 替我们维护一份永远没人读的在线状态，还要往下发 `presence_state` / `presence_diff`。
     * `broadcast.self = false` 留着无害（广播来自数据库，本来也不归属这条 socket）。
     */
    private fun joinFrame(conversationId: Long): String =
        """{"topic":"realtime:chat:$conversationId","event":"phx_join",""" +
            """"payload":{"config":{"broadcast":{"self":false}}},"ref":"1"}"""

    private fun heartbeatFrame(ref: Int): String =
        """{"topic":"phoenix","event":"heartbeat","payload":{},"ref":"$ref"}"""

    private companion object {
        /** 一条连接最多试几次就不再纠缠：剩下的交给轮询，别让手机一直重连。 */
        const val MaxAttempts = 6

        /** Supabase 的心跳窗口是 30 秒，早一点发，别卡在边上。 */
        const val HeartbeatMs = 25_000L

        /** 握手上限：连不上要尽快认输，不能让页面一直以为有推送。 */
        const val ConnectTimeoutMs = 10_000L

        /** 发完 join 多久没回执就算没加进去。正常是一次往返的事，10 秒已经非常宽松。 */
        const val JoinTimeoutMs = 10_000L

        fun backoffMillis(attempt: Int): Long {
            val shift = attempt.coerceAtMost(5)
            return minOf(30_000L, 1_000L shl shift)
        }

        /** join 的回执：Phoenix 的 `phx_reply` + `status: ok`。 */
        fun isJoinReply(text: String): Boolean =
            text.contains("\"event\":\"phx_reply\"") && text.contains("\"status\":\"ok\"")

        /** 明确拒绝：回执说 error，或者频道直接崩了（`phx_error`）。 */
        fun isJoinRefusal(text: String): Boolean =
            text.contains("\"event\":\"phx_error\"") ||
                (text.contains("\"event\":\"phx_reply\"") && text.contains("\"status\":\"error\""))

        /** 只认「这个频道里有人说了 new_message」这一种下行，其它一律当噪音。 */
        fun mentionsNewMessage(text: String): Boolean =
            text.contains("\"event\":\"broadcast\"") && text.contains("new_message")

        /**
         * payload 里那条消息的 id：`{"conversation_id":12,"id":2310}`。
         *
         * 解析不出来（后端换了 payload 形状）就回 null——调用方按 null 当「有变化但不知道是哪条」，
         * 退回增量那条路，不猜、也不丢这次信号。
         */
        fun messageIdOf(text: String): Long? =
            MESSAGE_ID.find(text)?.groupValues?.getOrNull(1)?.toLongOrNull()

        private val MESSAGE_ID = Regex("\"id\"\\s*:\\s*(\\d+)")

        /** `https://<ref>.supabase.co/rest/v1/rpc/` → `wss://<ref>.supabase.co/realtime/v1/websocket?...`。 */
        fun socketUrlOf(restUrl: String): String {
            val host = restUrl.substringBefore("/rest/v1").trimEnd('/')
            val socketHost = when {
                host.startsWith("https://") -> "wss://" + host.removePrefix("https://")
                host.startsWith("http://") -> "ws://" + host.removePrefix("http://")
                else -> host
            }
            return "$socketHost/realtime/v1/websocket"
        }
    }
}
