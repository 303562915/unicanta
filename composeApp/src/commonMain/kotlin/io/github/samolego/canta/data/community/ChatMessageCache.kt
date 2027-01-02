package io.github.samolego.canta.data.community

/**
 * 一条会话最近一次画出来的那一屏消息。
 *
 * 和 [ConversationCache] 一个理由：聊天页每次被导航进来都是新的 Composable 实例，`remember` 跟着
 * 一起没了，于是从消息页点进一个刚看过的会话，又要先看一次「… → 等网络 → 才出现」，而那几条
 * 刚才明明就在屏幕上。
 *
 * 只活在内存里，没有持久化：重启后重拉一次是应该的（后端可能已经变了），这里解决的是
 * 「页面之间来回切不要重拉」，不是「离线也能看」。
 *
 * 按会话号分份：不同会话的消息绝不能互相串。读写在 Compose 主线程，所以不加锁——最坏情况是
 * 某一帧读到上一份，而它只是一份 UI 快照。
 */
object ChatMessageCache {

    /** 一份最多留多少条：够填满首屏（`ChatPageSize` 是 30），多留一点是为了滚一两屏也不空。 */
    private const val LIMIT = 60

    /**
     * 最多留几个会话。
     *
     * 条目按会话号累加、以前没有上限：一天里进过几十个会话，就是几十份快照常驻内存。12 个足够
     * 「消息页 → 会话 → 退回来」这一圈来回切，再多也只是把没人在看的正文留在堆里。淘汰按插入
     * 顺序（`LinkedHashMap` 的队首），被丢掉的那份下次进来重拉一次，和没有缓存一样。
     */
    private const val MAX_CONVERSATIONS = 12

    private val entries = LinkedHashMap<Long, List<ChatMessage>>()

    /**
     * 盘上那一份（见 [ChatMessageStore]）。
     *
     * 内存这份活不过进程，冷启动时它是空的——那正是「点进会话还要等几秒」的原因。接上磁盘之后，
     * 最近几个会话的首屏从本地文件里直接读出来。
     */
    private var store: ChatMessageStore? = null

    /** 接上磁盘缓存。App 启动时调一次。 */
    fun bind(store: ChatMessageStore) {
        this.store = store
    }

    /** 这个会话上次画出来的那些；没看过就是 null（第一次进，或者刚被清掉）。 */
    fun get(conversationId: Long): List<ChatMessage>? {
        if (conversationId <= 0L) return null
        entries[conversationId]?.let { return it }
        // 冷启动：内存空，但盘上可能有最近几个会话的最后几条。
        return store?.read(conversationId)?.takeIf { it.isNotEmpty() }
    }

    /**
     * 整份换掉。
     *
     * 留的是**最新的**那些（按 id 从大到小的尾巴）：缓存的意义是「点进来先看见最近的对话」，
     * 留一堆很早以前的历史对第一屏没有帮助。
     */
    fun put(conversationId: Long, messages: List<ChatMessage>) {
        if (conversationId <= 0L) return
        if (messages.isEmpty()) {
            invalidate(conversationId)
            return
        }
        // 先删再塞：LinkedHashMap 对已存在的键不会挪位置，不删的话「刚看过的会话」会停在队首，
        // 下一个被挤出去的恰好是它。
        entries.remove(conversationId)
        entries[conversationId] = if (messages.size <= LIMIT) {
            messages
        } else {
            messages.sortedBy { it.id }.takeLast(LIMIT)
        }
        // 会话数到顶：把最早塞进来的那份挤出去，别让这张表跟着「今天点过多少个会话」无限长。
        while (entries.size > MAX_CONVERSATIONS) {
            val oldest = entries.keys.firstOrNull() ?: break
            entries.remove(oldest)
        }
        store?.write(conversationId, messages)
    }

    /** 丢掉一条会话的缓存（清空聊天记录之后用）。 */
    fun invalidate(conversationId: Long) {
        if (conversationId <= 0L) return
        entries.remove(conversationId)
        store?.remove(conversationId)
    }

    /** 全扔：退出、清数据这类场景。 */
    fun invalidateAll() {
        entries.clear()
    }
}
