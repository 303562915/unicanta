package io.github.samolego.canta.data.community

import kotlinx.coroutines.flow.Flow

/**
 * 实时通道报上来的两件事。
 *
 * 分成「加进去了」和「有变化」两种，是因为这两件事的后果完全不同：只有**真的加进了频道**，
 * 页面才敢把兜底轮询放慢；只连上 TCP / 只发出 join 帧都不算——被墙、key 不对、频道被禁的时候，
 * 这三种情况看起来都像"连上了"，旧实现就是在这里把轮询提前调成 10 秒的。
 */
sealed interface ChatLiveEvent {

    /** 服务端回了 ready：从现在起「有人推」这句话才成立。 */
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
     */
    fun updates(conversationId: Long): Flow<ChatLiveEvent>
}
