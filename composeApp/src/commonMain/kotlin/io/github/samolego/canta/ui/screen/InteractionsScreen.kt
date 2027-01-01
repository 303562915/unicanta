package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material3.CircularProgressIndicator
import io.github.samolego.canta.ui.component.GlassDropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.samolego.canta.data.cache.ScreenCache
import kotlinx.serialization.Serializable
import io.github.samolego.canta.data.community.COMMENT_KIND_APP
import io.github.samolego.canta.data.community.InboxCursors
import io.github.samolego.canta.data.community.InboxFilter
import io.github.samolego.canta.data.community.InboxItem
import io.github.samolego.canta.data.community.InboxKind
import io.github.samolego.canta.data.community.InboxSummary
import io.github.samolego.canta.data.community.MyComment
import io.github.samolego.canta.data.community.Page
import io.github.samolego.canta.data.community.PlanRepository
import io.github.samolego.canta.data.community.SocialPerson
import io.github.samolego.canta.data.community.SocialRepository
import io.github.samolego.canta.data.community.matching
import io.github.samolego.canta.data.community.newestInboxCommentId
import io.github.samolego.canta.data.community.newestPerKind
import io.github.samolego.canta.ui.component.CantaDialog
import io.github.samolego.canta.ui.component.MyCommentRow
import io.github.samolego.canta.ui.component.PersonAvatar
import io.github.samolego.canta.ui.component.ScrollToTopEffect
import io.github.samolego.canta.ui.component.UnreadRed
import io.github.samolego.canta.ui.component.commentTargetLabel
import io.github.samolego.canta.ui.fl.FlBarButton
import io.github.samolego.canta.ui.fl.FlGlyph
import io.github.samolego.canta.ui.fl.FlGlyphIcon
import io.github.samolego.canta.ui.fl.FlGlyphs
import io.github.samolego.canta.ui.fl.FlText
import io.github.samolego.canta.ui.fl.FlTopBarHeight
import io.github.samolego.canta.util.BeijingTime
import io.github.samolego.canta.util.currentTimeMillis
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import io.github.samolego.canta.generated.resources.cancel
import io.github.samolego.canta.generated.resources.delete
import io.github.samolego.canta.generated.resources.inter_back
import io.github.samolego.canta.generated.resources.inter_clear_action
import io.github.samolego.canta.generated.resources.inter_clear_body
import io.github.samolego.canta.generated.resources.inter_clear_done
import io.github.samolego.canta.generated.resources.inter_clear_failed
import io.github.samolego.canta.generated.resources.inter_clear_title
import io.github.samolego.canta.generated.resources.inter_comment_a11y
import io.github.samolego.canta.generated.resources.inter_delete_body
import io.github.samolego.canta.generated.resources.inter_delete_comment
import io.github.samolego.canta.generated.resources.inter_delete_failed
import io.github.samolego.canta.generated.resources.inter_deleted
import io.github.samolego.canta.generated.resources.inter_empty_pane
import io.github.samolego.canta.generated.resources.inter_err_network
import io.github.samolego.canta.generated.resources.inter_err_reason
import io.github.samolego.canta.generated.resources.inter_follow_back
import io.github.samolego.canta.generated.resources.inter_followed
import io.github.samolego.canta.generated.resources.inter_followed_date
import io.github.samolego.canta.generated.resources.inter_followed_recent
import io.github.samolego.canta.generated.resources.inter_mutual
import io.github.samolego.canta.generated.resources.inter_hint
import io.github.samolego.canta.generated.resources.inter_kind_generic
import io.github.samolego.canta.generated.resources.inter_kind_heart
import io.github.samolego.canta.generated.resources.inter_kind_heart_many
import io.github.samolego.canta.generated.resources.inter_kind_like
import io.github.samolego.canta.generated.resources.inter_kind_like_many
import io.github.samolego.canta.generated.resources.inter_kind_plan_comment
import io.github.samolego.canta.generated.resources.inter_kind_reply
import io.github.samolego.canta.generated.resources.inter_like
import io.github.samolego.canta.generated.resources.inter_liked
import io.github.samolego.canta.generated.resources.inter_me
import io.github.samolego.canta.generated.resources.inter_no_comments
import io.github.samolego.canta.generated.resources.inter_no_comments_hint
import io.github.samolego.canta.generated.resources.inter_no_followers
import io.github.samolego.canta.generated.resources.inter_no_followers_hint
import io.github.samolego.canta.generated.resources.inter_no_page
import io.github.samolego.canta.generated.resources.inter_no_page_comment
import io.github.samolego.canta.generated.resources.inter_nothing
import io.github.samolego.canta.generated.resources.inter_reply_pill
import io.github.samolego.canta.generated.resources.inter_reply_prefix
import io.github.samolego.canta.generated.resources.inter_someone
import io.github.samolego.canta.generated.resources.inter_view_profile
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.StringResource
import io.github.samolego.canta.generated.resources.inter_menu_all
import io.github.samolego.canta.generated.resources.inter_tab_all
import io.github.samolego.canta.generated.resources.inter_tab_heart
import io.github.samolego.canta.generated.resources.inter_tab_mine
import io.github.samolego.canta.generated.resources.inter_tab_plan_comment
import io.github.samolego.canta.generated.resources.inter_tab_reply
import io.github.samolego.canta.generated.resources.refresh
import io.github.samolego.canta.generated.resources.Res

/** 一页互动消息从每个来源各取多少行。 */
private const val INTERACTION_PER_SOURCE = 8

/** 磁盘快照在这段时间内直接复用；过期才刷新，避免每次进入都读 D1。 */
private const val INTERACTION_CACHE_TTL_MS = 60_000L

private fun interactionCacheFresh(at: Long, now: Long = currentTimeMillis()): Boolean =
    at > 0L && now - at in 0 until INTERACTION_CACHE_TTL_MS

/** 顶栏现在只有两段：消息（标题带下拉菜单）和关注名单。 */
private enum class InteractionSection { MESSAGES, FOLLOWERS }

/** 关注那一栏的标题，左边菜单之外就它一个入口。 */
private const val FOLLOWERS_LABEL = "新关注我的"

/**
 * 消息这一栏里的分类，顺序就是下拉菜单的顺序。
 *
 * [filter] 是它落到 [InboxFilter] 的那一组；[InteractionMessages.MINE] 不在消息流里（那是「我
 * 写过的评论」，走 [PlanRepository.myCommentsPage]），所以为 null——这一栏是本地判断的，不看后端。
 */
private enum class InteractionMessages(
    val filter: InboxFilter?,
    val labelRes: StringResource,
    /** 菜单里的名字：顶栏那条叫「互动消息」，菜单第一项按后端的分组叫「全部消息」。 */
    val menuLabelRes: StringResource = labelRes,
) {
    ALL_MESSAGES(InboxFilter.ALL, Res.string.inter_tab_all, Res.string.inter_menu_all),
    REPLY(InboxFilter.REPLY, Res.string.inter_tab_reply),
    PLAN_COMMENT(InboxFilter.PLAN_COMMENT, Res.string.inter_tab_plan_comment),
    HEART(InboxFilter.HEART, Res.string.inter_tab_heart),
    MINE(null, Res.string.inter_tab_mine),
}

/**
 * 这一屏上一次画出来的样子，整份进 [ScreenCache]。
 *
 * 只放画一屏要用的只读数据：三段列表、两段计数、以及翻页游标。MutableState、协程、回调、
 * 对话框开关都不在这里——那些是「这一次会话里的事」，下一次进来该从干净的状态开始。
 *
 * 所有字段捆在一起进出一趟，是因为它们来自同一屏：分开存会出现「消息是新的、关注是旧的」
 * 这种半新半旧的中间态，而这三段是同一个顶栏下的三栏。
 *
 * [mine] 为 null 表示「我的评论」这一栏还没拉过，**和「拉过、但一条都没有」不是一回事**（后者是空列表）：
 * 菜单里那个「我的评论 · N」只有在真读过之后才写得出来，没读过就该按没读过画。
 */
@Serializable
private data class InteractionsSnapshot(
    val inbox: List<InboxItem>,
    val inboxHasMore: Boolean,
    /** 屏幕上这一页是从 offset 0 取到的，恢复后翻页要接着这个游标走，不然会重取第一屏。 */
    val inboxOffset: Int,
    val summary: InboxSummary,
    val followers: List<SocialPerson>,
    val mine: List<MyComment>?,
    val mineHasMore: Boolean,
    val inboxAt: Long = 0L,
    val followersAt: Long = 0L,
    val mineAt: Long = 0L,
)

/**
 * 这一页缓存的槽位：按身份分。
 *
 * 身份为空（调用方是从 `DeviceIdentity.current(...)` 异步取的，第一帧就是空串）时返回空串——
 * 空键会把所有人的互动、关注、评论串进同一个槽位；[ScreenCache] 本身也会丢弃空键的写入，
 * 所以那一帧宁可没有缓存，也不能画错人。
 */
private fun interactionsCacheKey(owner: String): String =
    if (owner.isEmpty()) "" else "screen:interactions:$owner"

/**
 * 「互动消息」页：别人对我做过什么、我自己写过什么，以及谁新近关注了我。
 *
 * 三件事画在一个页面里，因为它们是同一个消息中心的三个问题：*别人对我做过什么*（回复、方案下的
 * 评论、点赞、认同）走 [PlanRepository.inboxPage]，*我自己写过什么* 走
 * [PlanRepository.myCommentsPage]，*谁刚关注了我* 走 [SocialRepository.followersOf]。顶栏标题点开
 * 是一个下拉菜单，五条分类（全部消息 / 回复我的 / 方案评论 / 赞与收藏 / 我的评论）在那里选；
 * 「我的评论」从「我的」页搬到了这里，因为它和互动是同一件事的两面：一个看别人对我做了什么，
 * 一个看我做过什么。
 *
 * 「我的评论」里的每一行点下去都带着评论 id 交给调用方，落到方案 / 应用详情页的那条评论上：
 * 那一页会把它排到评论最前面、自动展开它的回复，并滚到评论那一段——不然一百多个包的行会把答案
 * 埋到屏幕下面去。
 *
 * 名单只翻一页：消息流是一年一年长出来的历史，所以要分页（滚到底再问下一段 offset）；
 * 关注列表是当下的状态，一次给全。
 *
 * 打开消息这一栏，就等于把它们读过：第一页到货后把「最新的一条」和「后端计数时的那个瞬间」
 * 交回上层（[onInboxSeen]），红点靠那对值熄灭，而不是靠本页记住看了几行。
 */
@Composable
fun InteractionsScreen(
    repository: PlanRepository,
    social: SocialRepository,
    owner: String,
    token: String,
    /** 这台设备签评论用的名字：只是「我的评论」那一行的头像首字。 */
    author: String = "",
    seenAt: String = "",
    unreadCount: Int = 0,
    /**
     * 这一趟看到了什么：最新的一条评论 id，和四条已读位置编码后的字符串
     * （[io.github.samolego.canta.data.community.InboxCursors.encode]）。
     *
     * 第二个参数不是"后端计数的那一瞬间"，而是**本页真正画出来过的东西**合并之后的位置——
     * 上游直接 `AppNoteStore.markInboxSeen(it)` 落盘即可。
     */
    onInboxSeen: (newestCommentId: Long, cursors: String) -> Unit = { _, _ -> },
    onOpenPlanComment: (planId: Long, commentId: Long) -> Unit = { id, _ -> },
    onOpenAppComment: (packageName: String, commentId: Long) -> Unit = { pkg, _ -> },
    /** 机场评论的落点：那条机场 + 评论号（见「我的评论」的 [MyComment.ref]）。 */
    onOpenAirportComment: (airportId: Long, commentId: Long) -> Unit = { id, _ -> },
    /** 推荐评论的落点：社区条目 id + 评论号。 */
    onOpenRecommendComment: (suggestionId: Long, commentId: Long) -> Unit = { id, _ -> },
    /** 点行头像看那个人的主页；后端没给身份号时行内不挂这个点击。 */
    onOpenProfile: (owner: String) -> Unit = {},
    onNavigateBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    // 下面这些提示在协程 / 回调里赋值，那里读不了 stringResource，先在这里取好。
    val txtDeleted = stringResource(Res.string.inter_deleted)
    val txtDeleteFailed = stringResource(Res.string.inter_delete_failed)
    val txtClearDone = stringResource(Res.string.inter_clear_done)
    val txtClearFailed = stringResource(Res.string.inter_clear_failed)
    val txtNoPage = stringResource(Res.string.inter_no_page)
    val txtNoPageComment = stringResource(Res.string.inter_no_page_comment)
    val networkError = stringResource(Res.string.inter_err_network)
    val reasonTemplate = stringResource(Res.string.inter_err_reason)

    // 顶栏的两段；消息段里再选分类。两个状态分开记，是因为「切到关注再切回来」要回到原来的分类。
    var section by remember { mutableStateOf(InteractionSection.MESSAGES) }
    var messages by remember { mutableStateOf(InteractionMessages.ALL_MESSAGES) }
    // 上一屏留下的那一份先摆上：这一页每次被导航进来都是新的 Composable 实例，`remember` 跟着一起
    // 没了，所以快照放在进程级的 [ScreenCache] 里。有它就直接画，没有再走一次完整加载。
    //
    // 按 [cacheKey] 做 remember 的键：身份是异步到的，`owner` 从空串变成真身份时这几个状态会按缓存
    // 重新初始化一次，那一刻缓存才接得上（不是每次重组都重来——键没变就不重跑）。
    val cacheKey = interactionsCacheKey(owner)
    val cached = remember(cacheKey) {
        if (cacheKey.isEmpty()) null else ScreenCache.get<InteractionsSnapshot>(cacheKey)
    }
    var inbox by remember(cacheKey) {
        mutableStateOf(
            cached?.let { Page(it.inbox, it.inboxHasMore) } ?: Page.EMPTY,
        )
    }
    var inboxOffset by remember(cacheKey) { mutableIntStateOf(cached?.inboxOffset ?: 0) }
    var summary by remember(cacheKey) { mutableStateOf(cached?.summary ?: InboxSummary.EMPTY) }
    var inboxAt by remember(cacheKey) { mutableLongStateOf(cached?.inboxAt ?: 0L) }
    // 清除成功会让在途的旧列表响应作废，避免它晚一步回来又把通知写回缓存。
    var inboxGeneration by remember(cacheKey) { mutableIntStateOf(0) }
    var loading by remember(cacheKey) {
        mutableStateOf(cached == null || !interactionCacheFresh(cached.inboxAt))
    }
    var reloadTick by remember(cacheKey) { mutableIntStateOf(0) }
    var inForeground by remember { mutableStateOf(true) }
    LaunchedEffect(owner, token, section, messages, inboxAt) {
        if (section != InteractionSection.MESSAGES || messages == InteractionMessages.MINE) return@LaunchedEffect
        val age = if (inboxAt > 0L) (currentTimeMillis() - inboxAt).coerceAtLeast(0L) else 0L
        val remaining = INTERACTION_CACHE_TTL_MS - age
        delay(if (remaining in 1L until INTERACTION_CACHE_TTL_MS) remaining else INTERACTION_CACHE_TTL_MS)
        if (inForeground) reloadTick++
        while (true) {
            delay(INTERACTION_CACHE_TTL_MS)
            if (inForeground) reloadTick++
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        inForeground = true
        if (section == InteractionSection.MESSAGES &&
            messages != InteractionMessages.MINE &&
            !interactionCacheFresh(inboxAt)
        ) {
            reloadTick++
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { inForeground = false }
    /**
     * 这一趟是否已经从后端拉到过首屏。
     *
     * 红点（[onInboxSeen]）只在这一趟**真读到新数据**之后才熄灭，不能靠"缓存里有消息"就算读过：
     * 缓存是上一趟画出来的东西，人刚进页面、一个字都还没看，红点就没了，等于把"有新消息"
     * 这件事直接抹掉。有缓存时这一屏也不再空白，所以把熄灭推到网络回来那一刻并不耽误什么。
     */
    var freshLoaded by remember(cacheKey) { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }

    var followers by remember(cacheKey) { mutableStateOf(cached?.followers.orEmpty()) }
    var followersAt by remember(cacheKey) { mutableLongStateOf(cached?.followersAt ?: 0L) }
    var followersLoading by remember { mutableStateOf(false) }
    var followersError by remember { mutableStateOf<String?>(null) }
    // 正在写关注关系的那一行：写的时候按钮先别理手指，免得一次点击写两遍。
    var followBusy by remember { mutableStateOf("") }

    // 「我的评论」：这台设备写过的评论，按身份取，一页一页往下读。
    var mine by remember(cacheKey) {
        mutableStateOf(
            cached?.mine?.let { comments -> Page(comments, cached.mineHasMore) } ?: Page.EMPTY,
        )
    }
    // 只有读过一次之后，菜单里才写得出条数；没读过就画「我的评论」四个字，不先报一个 0。
    // 缓存里有这一栏就等于读过——那是上一次真读到的结果，不是空的。
    var mineLoaded by remember(cacheKey) { mutableStateOf(cached?.mine != null) }
    var mineAt by remember(cacheKey) { mutableLongStateOf(cached?.mineAt ?: 0L) }
    var mineLoading by remember { mutableStateOf(false) }
    var mineLoadingMore by remember { mutableStateOf(false) }
    var mineError by remember { mutableStateOf<String?>(null) }
    // 点了垃圾桶的那条：删评论是要收走的，先问一句。
    var pendingDelete by remember { mutableStateOf<MyComment?>(null) }
    var pendingClear by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    // 删完 / 删不掉的回执，摆在这一栏顶上。
    var notice by remember { mutableStateOf<String?>(null) }
    // 这一趟里我点过赞的评论：后端只回一个总数，这一页不回读，所以先按会话记住自己那条。
    var likedRows by remember { mutableStateOf(setOf<Long>()) }

    /**
     * 把现在画在屏幕上的这一版写回缓存，下一次进来先画它。
     *
     * 三栏是分三次拉到的（消息首屏、关注名单、我的评论），所以每次回来都整份重写一遍：只换自己
     * 那一段的话，三处调用各要维护一份「其余两段现在是谁」，读起来比写全份更容易错。
     *
     * 没拉过的「我的评论」一律记成 null 而不是空列表：记空的话，下一次进来会把「还没拉过」画成
     * 「一条都没写过」，而这两件事在界面上是不同的空态。
     */
    val commitCache: () -> Unit = {
        if (cacheKey.isNotEmpty()) {
            ScreenCache.put(
                cacheKey,
                InteractionsSnapshot(
                    inbox = inbox.items,
                    inboxHasMore = inbox.hasMore,
                    inboxOffset = inboxOffset,
                    summary = summary,
                    followers = followers,
                    mine = if (mineLoaded) mine.items else null,
                    mineHasMore = mineLoaded && mine.hasMore,
                    inboxAt = inboxAt,
                    followersAt = followersAt,
                    mineAt = mineAt,
                ),
            )
        }
    }

    val inboxListState = rememberLazyListState()
    val followersListState = rememberLazyListState()
    val mineListState = rememberLazyListState()

    // 双击底栏「消息」那一格：三个分页各自的列表回顶部（不在屏幕上的那些本来就在顶上，不动）。
    ScrollToTopEffect(inboxListState)
    ScrollToTopEffect(followersListState)
    ScrollToTopEffect(mineListState)

    // 首屏：一次消息页 + 一次计数。**页在前、计数在后**，顺序不能换：
    //
    // 计数（`inboxSummary`）里的「这一栏读过没有」只认**真的送到过屏幕上**的行
    // （`servedSinceCount`，由 `inboxPage` 收集）。先计数、后取页的话，这一趟计数发生时那一份
    // 送达记录还是上一趟的（冷启动时是空的），于是四栏都算「有新东西但没露过面」，位置一格都
    // 不往前推 —— 人进去了、看完了、退出来，红点还在，得再点一次才消。这就是「点进去返回，
    // 已读不及时」。
    //
    // 反过来先取页：这一趟真画出来的行先记进送达记录，紧接着的计数才把它们算成本次看过。
    // 磁盘快照一分钟内直接展示，不重复打 D1；过期或进入后的定时刷新才用 CF 返回的这一页替换旧页。
    LaunchedEffect(owner, token, reloadTick, section, messages) {
        if (section != InteractionSection.MESSAGES || messages == InteractionMessages.MINE) return@LaunchedEffect
        if (owner.isEmpty() && token.isEmpty()) return@LaunchedEffect
        if (interactionCacheFresh(inboxAt)) return@LaunchedEffect
        loading = true
        freshLoaded = false
        loadError = null
        val generation = inboxGeneration
        try {
            val freshInbox = repository.inboxPage(owner, token, offset = 0, perSource = INTERACTION_PER_SOURCE)
            val freshSummary = repository.inboxSummary(owner, token, seenAt)
            if (generation != inboxGeneration) return@LaunchedEffect
            if (freshInbox == null || freshSummary == null) {
                loadError = networkError
                return@LaunchedEffect
            }
            summary = freshSummary
            inbox = freshInbox
            inboxOffset = INTERACTION_PER_SOURCE
            inboxAt = currentTimeMillis()
            freshLoaded = true
            loadError = null
            commitCache()
        } finally {
            loading = false
        }
    }

    // 滚到底才问下一页：用 [loadingMore] 挡一下，免得一次快滑排出十个一样的请求；按 key 合并，
    // 免得正好落在两页之间的那一行被画两次。
    val loadMore: () -> Unit = {
        if (!loadingMore) {
            scope.launch {
                loadingMore = true
                val generation = inboxGeneration
                val next = repository.inboxPage(
                    owner = owner,
                    token = token,
                    offset = inboxOffset,
                    perSource = INTERACTION_PER_SOURCE,
                )
                // 翻页失败不并进列表：空页会把 hasMore 改成 false，从此这一栏再不会往下问。
                if (generation != inboxGeneration) {
                    loadingMore = false
                    return@launch
                }
                if (next != null) {
                    inbox = Page(
                        items = (inbox.items + next.items)
                            .distinctBy { "${it.kind}-${it.id}-${it.createdAt}" }
                            .sortedByDescending { it.createdAt },
                        hasMore = next.hasMore,
                    )
                    inboxOffset += INTERACTION_PER_SOURCE
                    inboxAt = currentTimeMillis()
                    commitCache()
                    loadError = null
                } else {
                    loadError = networkError
                }
                loadingMore = false
            }
        }
    }

    // 消息这一栏被真正看见了，才算读过。交回去两样东西：最新的一条 id（旧的回复计数用），和
    // **四条已读游标**（本机存的就是这个编码）。「我的评论」不是消息流，不该把别的分类标成读过。
    //
    // `freshLoaded` 是那道闸：**只有这一趟从后端读到了新数据才熄红点**。少了它，上面那份缓存
    // 一画出来 `inbox.items` 就非空，人刚点进这一页、还没看一个字，红点就消失了。
    //
    // 游标不直接拿 `summary.checkedAt`：那只是后端按"送达记录"算出来的结果，有两条路会让它
    // 停在原地——(1) 这一趟的半路里到达记录还不全；(2) 某些行没有 `created_at`（老部署），
    // 计数认得它们、`newestPerKind` 认不出。两种情况的表现都是「人已经看完了，退出来红点还在」。
    // 所以这里把**本次真画在屏幕上的行**也并进去（每栏取更晚的那一个），再交给上层落盘。
    //
    // 页面本来就是空的（列表里一条都没画）而计数说还有新的：那就是这一页没有任何可看的东西，
    // 把四栏一起推到当前最新位置，别让一个永远点不出内容的红点挂着。
    LaunchedEffect(section, messages, inbox, summary, freshLoaded, seenAt) {
        if (!freshLoaded ||
            section != InteractionSection.MESSAGES ||
            messages == InteractionMessages.MINE
        ) {
            return@LaunchedEffect
        }
        val filter = messages.filter ?: return@LaunchedEffect
        val visibleRows = inbox.items.matching(filter)
        val checked = InboxCursors.decode(summary.checkedAt)
        val before = InboxCursors.decode(seenAt)
        val served = visibleRows.newestPerKind()
        var cursors = before
        filter.kinds().forEach { kind ->
            val unread = when (kind) {
                InboxKind.REPLY -> summary.replies
                InboxKind.PLAN_COMMENT -> summary.planComments
                InboxKind.COMMENT_HEART -> summary.commentHearts
                InboxKind.PLAN_HEART -> summary.planHearts
            }
            val seenThrough = served[kind].orEmpty().ifBlank {
                if (unread == 0) checked[kind] else ""
            }
            if (seenThrough.isNotEmpty()) cursors = cursors.with(kind, seenThrough)
        }
        if (cursors == before) return@LaunchedEffect
        val newestComment = if (filter == InboxFilter.HEART) 0L else {
            maxOf(newestInboxCommentId(visibleRows), summary.newestCommentId)
        }
        onInboxSeen(newestComment, cursors.encode())
    }

    // 关注列表：缓存过期才重新问，一分钟内的名单直接复用磁盘快照。
    LaunchedEffect(section, owner) {
        if (section == InteractionSection.FOLLOWERS && !interactionCacheFresh(followersAt)) {
            followersLoading = true
            followersError = null
            val generation = inboxGeneration
            val fresh = social.followersOf(owner, notificationsOnly = true)
            val failure = interactionErrorOf(social.lastError, social.lastFailureWasNetwork, networkError, reasonTemplate)
            if (generation == inboxGeneration) {
                // 失败不覆盖：缓存里那份关注名单比空列表有用，为什么没刷新由上面那一行说。
                if (failure == null) {
                    followers = fresh
                    followersAt = currentTimeMillis()
                    commitCache()
                }
                followersError = failure
            }
            followersLoading = false
        }
    }

    // 我的评论：缓存过期才问一次，新写的那一条刷新后才会出现；一次只一页，和关注列表同一套做法。
    //
    // [mineLoading] 用 try/finally 复位：切走那一栏会把 effect 取消，停在 `true` 的话这一栏就永久
    // 停在「…」上，切回来也再不会拉。
    LaunchedEffect(section, messages, owner, token) {
        if (section != InteractionSection.MESSAGES || messages != InteractionMessages.MINE) {
            return@LaunchedEffect
        }
        if (interactionCacheFresh(mineAt) && mineLoaded) return@LaunchedEffect
        mineLoading = true
        mineError = null
        try {
            val fresh = repository.myCommentsPage(owner, token, offset = 0)
            val failure = interactionErrorOf(
                repository.lastError,
                repository.lastFailureWasNetwork,
                networkError,
                reasonTemplate,
            )
            // 失败不覆盖屏幕上那一份（可能是上一次进来留下的缓存），只把原因摆在顶上。
            mineLoaded = true
            if (failure == null) {
                mine = fresh
                mineAt = currentTimeMillis()
                commitCache()
            }
            mineError = failure
        } finally {
            mineLoading = false
        }
    }

    /** 「我的评论」滚到底时再问下一页；和互动消息那一栏同一套挡板与去重。 */
    val loadMoreMine: () -> Unit = {
        if (!mineLoadingMore) {
            scope.launch {
                mineLoadingMore = true
                val next = repository.myCommentsPage(owner, token, offset = mine.items.size)
                val failure = interactionErrorOf(
                    repository.lastError,
                    repository.lastFailureWasNetwork,
                    networkError,
                    reasonTemplate,
                )
                if (failure == null) {
                    mine = Page(
                        items = (mine.items + next.items).distinctBy { it.id },
                        hasMore = next.hasMore,
                    )
                    mineAt = currentTimeMillis()
                    commitCache()
                }
                mineError = failure
                mineLoadingMore = false
            }
        }
    }

    pendingDelete?.let { comment ->
        CantaDialog(
            onDismissRequest = { pendingDelete = null },
            title = stringResource(Res.string.inter_delete_comment),
            buttons = {
                TextButton(onClick = { pendingDelete = null }) { Text(stringResource(Res.string.cancel)) }
                TextButton(onClick = {
                    pendingDelete = null
                    scope.launch {
                        val ok = repository.deleteComment(comment.id, owner, token)
                        notice = if (ok) txtDeleted else txtDeleteFailed
                        // 删完当场从列表里拿掉：等下一次进这一栏太慢，人也看不出来删没删掉。
                        if (ok) {
                            mine = Page(mine.items.filterNot { it.id == comment.id }, mine.hasMore)
                            mineAt = currentTimeMillis()
                            // 缓存一起改：不改的话下一次进来先画出来的那条还能点，而它其实已经没了。
                            commitCache()
                        }
                    }
                }) {
                    Text(stringResource(Res.string.delete), color = MaterialTheme.colorScheme.error)
                }
            },
        ) {
            Text(
                text = stringResource(Res.string.inter_delete_body, comment.body.take(40)),
                fontSize = 12.sp,
            )
        }
    }

    if (pendingClear) {
        CantaDialog(
            onDismissRequest = { if (!clearing) pendingClear = false },
            title = stringResource(Res.string.inter_clear_title),
            buttons = {
                TextButton(enabled = !clearing, onClick = { pendingClear = false }) {
                    Text(stringResource(Res.string.cancel))
                }
                TextButton(enabled = !clearing, onClick = {
                    pendingClear = false
                    clearing = true
                    scope.launch {
                        val ok = repository.inboxClear(token)
                        if (ok) {
                            inboxGeneration++
                            inbox = Page.EMPTY
                            inboxOffset = 0
                            summary = InboxSummary.EMPTY
                            inboxAt = currentTimeMillis()
                            followers = emptyList()
                            followersAt = currentTimeMillis()
                            followersError = null
                            loadError = null
                            freshLoaded = false
                            likedRows = emptySet()
                            notice = txtClearDone
                            commitCache()
                            // 让消息页的未读计数立刻重算（服务端已按清除水位返回 0）。
                            onInboxSeen(0L, seenAt)
                        } else {
                            notice = txtClearFailed
                        }
                        clearing = false
                    }
                }) {
                    Text(
                        text = stringResource(Res.string.delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
        ) {
            Text(
                text = stringResource(Res.string.inter_clear_body),
                fontSize = 12.sp,
            )
        }
    }

    /** 打开一行：方案评论落到方案页的那条评论上，应用评论落到应用页的那条评论上，机场 / 推荐同理。 */
    val open: (InboxItem) -> Unit = { item ->
        val commentId = item.commentIdOrZero
        val pkg = item.packageOrNull()
        val planId = item.planIdOrNull()
        val airportId = item.airportIdOrNull()
        val recommendId = item.recommendIdOrNull()
        when {
            pkg != null -> if (pkg.isNotEmpty()) onOpenAppComment(pkg, commentId)
            planId != null -> onOpenPlanComment(planId, commentId)
            airportId != null -> onOpenAirportComment(airportId, commentId)
            recommendId != null -> onOpenRecommendComment(recommendId, commentId)
            // 落点丢了（老后端没有 ref 列，或推荐的地址不在目录里）：说一句，不让这一下变成没反应。
            else -> notice = txtNoPage
        }
    }

    /**
     * 打开我写的一条评论：带的是**这条评论自己的 id**，不是它下面某条回复的 id。
     *
     * 于是详情页会把这一条排到评论最前面、展开它的回复、并滚到评论那一段——「我的评论」点一条，
     * 看到的就是自己写的那一行，而不是一整页包的列表头。
     */
    val openMine: (MyComment) -> Unit = { comment ->
        val plan = comment.planIdOrNull()
        val pkg = comment.packageOrNull()
        val airport = comment.airportIdOrNull()
        val recommend = comment.recommendIdOrNull()
        when {
            pkg != null -> onOpenAppComment(pkg, comment.id)
            plan != null -> onOpenPlanComment(plan, comment.id)
            airport != null -> onOpenAirportComment(airport, comment.id)
            recommend != null -> onOpenRecommendComment(recommend, comment.id)
            // 落点丢了（老后端没有 ref 列，或推荐的地址不在目录里）：说一句，不让这一下变成"点了没反应"。
            else -> notice = txtNoPageComment
        }
    }

    /** 关注 / 取关。写成功才改本行，写失败把原因摆到列表顶上。 */
    val toggleFollow: (SocialPerson) -> Unit = { person ->
        if (followBusy.isEmpty()) {
            scope.launch {
                followBusy = person.id
                val following = social.setFollow(owner, person.id, !person.iFollow)
                val reason = interactionErrorOf(social.lastError, social.lastFailureWasNetwork, networkError, reasonTemplate)
                if (reason == null) {
                    followersError = null
                    followers = followers.map { row ->
                        if (row.id == person.id) row.copy(iFollow = following) else row
                    }
                    followersAt = currentTimeMillis()
                    // 回关是这一栏里唯一会改数据的地方，缓存跟着改，否则切回来先画的还是「回关」。
                    commitCache()
                } else {
                    followersError = reason
                }
                followBusy = ""
            }
        }
    }

    Scaffold(
        topBar = {
            InteractionsTopBar(
                section = section,
                messages = messages,
                mineCount = if (mineLoaded) mine.items.size else null,
                unreadCount = unreadCount,
                onSelectMessages = {
                    messages = it
                    section = InteractionSection.MESSAGES
                },
                onToggleSection = {
                    section = if (section == InteractionSection.MESSAGES) {
                        InteractionSection.FOLLOWERS
                    } else {
                        // 切回消息时保留上次选的分类，只有第一次进来才是「全部消息」。
                        InteractionSection.MESSAGES
                    }
                },
                clearing = clearing,
                onClear = { pendingClear = true },
                onNavigateBack = onNavigateBack,
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            // 这一栏该看的行：ALL 就是全部，其余按 kind 过一遍。过滤在本地做，不额外问后端。
            val visibleInbox = messages.filter?.let { filter -> inbox.items.matching(filter) }
                ?: inbox.items
            // 下一页只在这一栏、还有页、而且没有正在加载的时候才问。
            InteractionEndlessScroll(
                state = inboxListState,
                enabled = section == InteractionSection.MESSAGES &&
                    messages != InteractionMessages.MINE &&
                    inbox.hasMore &&
                    !loadingMore,
                onEnd = loadMore,
            )
            InteractionEndlessScroll(
                state = mineListState,
                enabled = section == InteractionSection.MESSAGES &&
                    messages == InteractionMessages.MINE &&
                    mine.hasMore &&
                    !mineLoadingMore,
                onEnd = loadMoreMine,
            )
            if (section == InteractionSection.FOLLOWERS) {
                Column(modifier = Modifier.fillMaxSize()) {
                    followersError?.let { reason -> InteractionErrorLine(reason) }
                    when {
                        followersLoading && followers.isEmpty() ->
                            Text("…", fontSize = 12.sp, modifier = Modifier.padding(14.dp))

                        followers.isEmpty() -> InteractionEmptyNotice(
                            title = stringResource(Res.string.inter_no_followers),
                            hint = stringResource(Res.string.inter_no_followers_hint),
                        )

                        else -> LazyColumn(
                            state = followersListState,
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            items(followers) { person ->
                                FollowerRow(
                                    person = person,
                                    busy = followBusy == person.id,
                                    onOpenProfile = { if (person.id.isNotEmpty()) onOpenProfile(person.id) },
                                    onToggleFollow = { toggleFollow(person) },
                                )
                            }
                        }
                    }
                }
            } else if (messages == InteractionMessages.MINE) {
                Column(modifier = Modifier.fillMaxSize()) {
                    mineError?.let { reason -> InteractionErrorLine(reason) }
                    notice?.let { line ->
                        Text(
                            text = line,
                            fontSize = 10.sp,
                            lineHeight = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
                        )
                    }
                    when {
                        (mineLoading || !mineLoaded) && mine.items.isEmpty() ->
                            Text("…", fontSize = 12.sp, modifier = Modifier.padding(14.dp))

                        mine.items.isEmpty() -> InteractionEmptyNotice(
                            title = stringResource(Res.string.inter_no_comments),
                            hint = stringResource(Res.string.inter_no_comments_hint),
                        )

                        else -> LazyColumn(
                            state = mineListState,
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            items(mine.items, key = { comment -> "mine-${comment.id}" }) { comment ->
                                MyCommentRow(
                                    // 头像首字：这台设备的名字，没名字时用「我」，反正这一栏全是自己的。
                                    author = author.ifBlank { stringResource(Res.string.inter_me) },
                                    // 这一栏全是自己的评论：有了身份号，头像就能显示自己那张照片。
                                    owner = owner,
                                    body = comment.body,
                                    targetLabel = commentTargetLabel(comment),
                                    createdAt = comment.createdAt,
                                    replies = comment.replies,
                                    likes = comment.likes,
                                    // 卡片式的一行：两侧留白交给这一层，列表里才是一条一条的。
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                    onOpen = { openMine(comment) },
                                    onDelete = { pendingDelete = comment },
                                )
                            }
                            if (mineLoadingMore) {
                                item(key = "mine-more") { InteractionLoadingMore() }
                            }
                        }
                    }
                }
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    // 「后端没回答」和「真的没人理你」长得一样，所以原因要摆在列表顶上。
                    loadError?.let { reason ->
                        InteractionErrorLine(reason)
                        TextButton(onClick = { reloadTick++ }) {
                            Text(stringResource(Res.string.refresh))
                        }
                    }
                    notice?.let { line ->
                        Text(
                            text = line,
                            fontSize = 10.sp,
                            lineHeight = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
                        )
                    }
                    when {
                        loading && inbox.items.isEmpty() ->
                            Text("…", fontSize = 12.sp, modifier = Modifier.padding(14.dp))
                        loadError != null && inbox.items.isEmpty() -> Unit

                        visibleInbox.isEmpty() -> InteractionEmptyNotice(
                            title = if (messages == InteractionMessages.ALL_MESSAGES) {
                                stringResource(Res.string.inter_nothing)
                            } else {
                                stringResource(Res.string.inter_empty_pane, stringResource(messages.labelRes))
                            },
                            hint = stringResource(Res.string.inter_hint),
                        )

                        else -> LazyColumn(
                            state = inboxListState,
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            items(
                                items = visibleInbox,
                                key = { row -> "${row.kind}-${row.id}-${row.createdAt}" },
                            ) { row ->
                                InteractionRow(
                                    item = row,
                                    onOpen = { open(row) },
                                    onOpenProfile = onOpenProfile,
                                    liked = row.commentIdOrZero in likedRows,
                                    // 赞落在这一行指向的那条评论上：先改本行，再把结果交给后端，
                                    // 失败就把这一下撤回去（总数以后端下次给的为准）。
                                    onLike = {
                                        val id = row.commentIdOrZero
                                        if (id > 0L) {
                                            val wanted = id !in likedRows
                                            likedRows = if (wanted) likedRows + id else likedRows - id
                                            scope.launch {
                                                val result = repository.likeComment(id, owner, wanted)
                                                if (result == null) {
                                                    likedRows = if (wanted) {
                                                        likedRows - id
                                                    } else {
                                                        likedRows + id
                                                    }
                                                }
                                            }
                                        }
                                    },
                                )
                            }
                            if (loadingMore) {
                                item(key = "interactions-more") { InteractionLoadingMore() }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 顶栏：左边返回（旁边挂未读数），两栏在屏幕中段对称内收，避开左侧控件并保持视觉居中。
 *
 * 参考图（抖音 / 汽水音乐的通知页）里，「互动消息 ⌃」和「新关注我的」是**紧挨着居中**的一对：
 * 当前那一栏是深色加粗、下面一条短下划线（点它弹分类菜单），另一栏是浅灰、点它换栏。返回箭头旁边
 * 那个小圆徽标是没读的消息数——它和列表里的红点、底栏的角标是同一个数。
 *
 * [mineCount] 为 null 表示「我的评论」还没读过：没读过就不写数字，写了「· 0」等于先说了一句假话。
 */
@Composable
private fun InteractionsTopBar(
    section: InteractionSection,
    messages: InteractionMessages,
    mineCount: Int?,
    unreadCount: Int,
    clearing: Boolean,
    onClear: () -> Unit,
    onSelectMessages: (InteractionMessages) -> Unit,
    onToggleSection: () -> Unit,
    onNavigateBack: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var expanded by remember { mutableStateOf(false) }
    val inMessages = section != InteractionSection.FOLLOWERS
    val messagesTitle = stringResource(Res.string.inter_tab_all)
    Column(
        modifier = Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars),
    ) {
        Box(modifier = Modifier.fillMaxWidth().height(FlTopBarHeight)) {
            // 左侧返回键和未读数占用空间；双栏整体略向中间收，标签中心避开左侧徽标。
            Row(
                modifier = Modifier
                    .fillMaxWidth(0.72f)
                    .height(FlTopBarHeight)
                    .align(Alignment.Center),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(FlTopBarHeight)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { if (inMessages) expanded = true else onToggleSection() },
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = messagesTitle,
                            style = if (inMessages) FlText.headline else FlText.subheadline,
                            color = if (inMessages) colors.onSurface else colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = if (inMessages) Modifier.titleUnderline(colors.primary) else Modifier,
                        )
                        Spacer(Modifier.width(3.dp))
                        FlGlyphIcon(glyph = FlGlyphs.chevronDown, size = 13.dp, tint = colors.onSurfaceVariant)
                    }
                    GlassDropdownMenu(
                        expanded = expanded,
                        onDismissRequest = { expanded = false },
                        modifier = Modifier.width(196.dp),
                    ) {
                        InteractionMessages.entries.forEach { option ->
                            val selected = option == messages
                            val tint = if (selected) colors.primary else colors.onSurfaceVariant
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = if (option == InteractionMessages.MINE && mineCount != null) {
                                            stringResource(option.menuLabelRes) + " · $mineCount"
                                        } else stringResource(option.menuLabelRes),
                                        fontSize = 13.sp,
                                        color = if (selected) colors.primary else colors.onSurface,
                                        maxLines = 1,
                                    )
                                },
                                onClick = { expanded = false; onSelectMessages(option) },
                                leadingIcon = {
                                    if (option == InteractionMessages.HEART) {
                                        Icon(Icons.Default.Favorite, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
                                    } else {
                                        FlGlyphIcon(glyph = menuGlyphOf(option), size = 16.dp, tint = tint)
                                    }
                                },
                                trailingIcon = if (selected) {
                                    { FlGlyphIcon(glyph = FlGlyphs.check, size = 14.dp, tint = tint) }
                                } else null,
                            )
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(FlTopBarHeight)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { if (inMessages) onToggleSection() },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = FOLLOWERS_LABEL,
                        style = if (inMessages) FlText.subheadline else FlText.headline,
                        color = if (inMessages) colors.onSurfaceVariant else colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = if (!inMessages) Modifier.titleUnderline(colors.primary) else Modifier,
                    )
                }
            }
            // 返回按钮叠在左半区上方，不改变两个标签的几何中心。
            Row(
                modifier = Modifier.align(Alignment.CenterStart).padding(start = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FlBarButton(
                    glyph = FlGlyphs.chevronBack,
                    contentDescription = stringResource(Res.string.inter_back),
                    onClick = onNavigateBack,
                    iconSize = 20.dp,
                    filled = false,
                )
                if (unreadCount > 0) {
                    Box(
                        modifier = Modifier.padding(start = 2.dp).size(20.dp).clip(CircleShape)
                            .background(colors.surfaceContainerHighest),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (unreadCount > 99) "99+" else unreadCount.toString(),
                            fontSize = 10.sp,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
            FlBarButton(
                glyph = FlGlyphs.delete,
                contentDescription = stringResource(Res.string.inter_clear_action),
                onClick = onClear,
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 4.dp),
                size = 40.dp,
                iconSize = 18.dp,
                filled = false,
                enabled = !clearing,
            )
        }
        HorizontalDivider(thickness = 0.5.dp, color = colors.outlineVariant.copy(alpha = 0.6f))
    }
}

/** 菜单里每一项的小图标；「赞与收藏」走 Material 的心形，不在这里。 */
private fun menuGlyphOf(option: InteractionMessages): FlGlyph = when (option) {
    InteractionMessages.ALL_MESSAGES -> FlGlyphs.appsList
    InteractionMessages.REPLY -> FlGlyphs.send
    InteractionMessages.PLAN_COMMENT -> FlGlyphs.profiles
    InteractionMessages.HEART -> FlGlyphs.info
    InteractionMessages.MINE -> FlGlyphs.edit
}

/**
 * 标题下面那条短粗下划线。
 *
 * 画在标题自己的绘制区域上（而不是另起一个 Box），所以宽度天然等于文字宽度。线的位置贴在文字
 * bounds 的**里面**（`size.height - stroke`）：画到 bounds 外面会被外层 Row 的 `clip` 切掉一截，
 * 看起来像条虚线。
 */
private fun Modifier.titleUnderline(color: Color): Modifier = drawBehind {
    val stroke = 2.dp.toPx()
    drawRoundRect(
        color = color,
        topLeft = Offset(0f, size.height - stroke),
        size = Size(size.width, stroke),
        cornerRadius = CornerRadius(stroke / 2f),
    )
}

/**
 * 一行互动：谁 + 做了什么 + 说了什么 + 什么时候，右下角给一个直接去回复的入口。
 *
 * 整行都能点，打开的地方和「回复评论」一样：一行新闻的价值在于跳到那条评论上，
 * 而不是在于读这三十个字。
 */
@Composable
private fun InteractionRow(
    item: InboxItem,
    onOpen: () -> Unit,
    onOpenProfile: (owner: String) -> Unit,
    /** 这一条后面那条评论我赞过没有（本机会话内记住的），决定小胶囊写「赞」还是「已赞」。 */
    liked: Boolean = false,
    onLike: () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    // 一行一条，不是一张卡：参考图里这一页是通栏白底 + 发丝分割线，卡片会把整列切成一格一格的。
    Column(modifier = Modifier.fillMaxWidth().background(colors.surface)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpen)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.Top) {
            // 头像是一块自己的入口：点开那个人的主页。行本身的点击仍然是开那条消息指向的页。
            // 右下角那个小圆标按事件类型换图：赞是心，回复/评论是气泡——不读字也看得出发生了什么。
            Box {
                InteractionAvatar(
                    name = item.actor,
                    owner = item.actorId,
                    size = 40.dp,
                    modifier = Modifier.clickable(
                        enabled = item.actorId.isNotEmpty(),
                        onClickLabel = stringResource(Res.string.inter_view_profile),
                    ) { onOpenProfile(item.actorId) },
                )
                InteractionKindBadge(kind = item.kind, modifier = Modifier.align(Alignment.BottomEnd))
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // 名字和动作短语一起占左边这一块，时间被 weight 挤到最右。
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = item.actor.ifBlank { stringResource(Res.string.inter_someone) },
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = interactionActionOf(item),
                            fontSize = 11.sp,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = interactionStampOf(item.createdAt),
                        fontSize = 9.sp,
                        color = colors.outline,
                        maxLines = 1,
                    )
                }
                Spacer(Modifier.height(3.dp))
                // 正文只留两行：这是列表，读得下去的那两行就够决定点不点开了。
                // 回复那种行按参考图的写法加「回复: 」前缀——一眼看出这是"他回了我哪句"，
                // 而不是一条没头没尾的话。（方案评论、点赞那些不加：名字那一行已经说了是什么事。）
                Text(
                    text = if (item.kind == InboxKind.REPLY) {
                    stringResource(Res.string.inter_reply_prefix) + item.body
                } else {
                    item.body
                },
                    fontSize = 13.sp,
                    lineHeight = 17.sp,
                    color = colors.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                // 动作行：只有「有人写了字」的那两种才有——回复、方案下的评论。参考图里
                // 「赞了你的评论 / 认同了你的方案」那种行下面没有按钮：那件事已经发生完了，
                // 摆一个「回复评论」在那儿只会让人以为要回复一句"谢谢"。
                val written = item.kind == InboxKind.REPLY || item.kind == InboxKind.PLAN_COMMENT
                if (written) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        InteractionPill(text = stringResource(Res.string.inter_reply_pill), onClick = onOpen)
                        if (item.commentIdOrZero > 0L) {
                            Spacer(Modifier.width(8.dp))
                            InteractionPill(
                                text = stringResource(
                        if (liked) Res.string.inter_liked else Res.string.inter_like,
                    ),
                                liked = liked,
                                heart = true,
                                onClick = onLike,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            // 右边只留一张缩略图。参考图里那个灰色圆底纸飞机只长在「某人访问了你的主页」那种行上
            // （那里没有正文可预览，纸飞机是"去 TA 主页"的入口）；回复、评论、赞这几种行右侧都是
            // 一张图，多画一个圆钮就多一个和整行重复的点击区。
            InteractionThumbnail(label = item.title.ifEmpty { item.target })
            }
        }
        InteractionDivider()
    }
}

/** 行与行之间那条发丝线：通栏白底的一列，靠它分出"这是一条一条的"。 */
@Composable
private fun InteractionDivider() {
    HorizontalDivider(
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
    )
}

/**
 * 头像右下角那颗类型小圆标：赞是心，回复与方案下的评论是气泡。
 *
 * 圆标压在头像上，边框用行的底色（白）描一圈，这样头像和人名之间的边界还是清楚的。
 */
@Composable
private fun InteractionKindBadge(kind: InboxKind, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val heart = kind == InboxKind.COMMENT_HEART || kind == InboxKind.PLAN_HEART
    Box(
        modifier = modifier
            .size(17.dp)
            .clip(CircleShape)
            .background(if (heart) colors.error else colors.primary)
            .border(1.5.dp, colors.surface, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = if (heart) Icons.Default.Favorite else Icons.Default.Chat,
            contentDescription = stringResource(
                        if (heart) Res.string.inter_like else Res.string.inter_comment_a11y,
                    ),
            modifier = Modifier.size(9.dp),
            tint = Color.White,
        )
    }
}

/**
 * 行尾那张小缩略图：目标的首字画在圆角方块里。
 *
 * 参考图那儿是一张真截图，后端没有这类图片可拿（只有标题 / 包名），所以用首字占住同一个形状，
 * 一行里"这是哪件事"的位置留着。
 */
@Composable
private fun InteractionThumbnail(label: String) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(42.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(colors.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label.trim().take(1).ifEmpty { "?" },
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            color = colors.onPrimaryContainer,
            maxLines = 1,
        )
    }
}

/**
 * 动作行里的小胶囊：「回复评论」「赞」「已赞」共用这一个形状。
 *
 * 照参考图：底色是**灰**的（不是主色的浅蓝），文字也灰；赞过之后不是把胶囊刷成实底，而是
 * 把里面那颗心换成**红的实心**、字换成「已赞」——一行里颜色只在心上有，眼睛一眼扫得到。
 *
 * [liked] 是「已经赞过了」；[heart] 打开时在文字前面画一颗心。
 */
@Composable
private fun InteractionPill(
    text: String,
    onClick: () -> Unit,
    liked: Boolean = false,
    glyph: FlGlyph? = null,
    heart: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(colors.surfaceContainerHighest)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when {
            heart -> Icon(
                imageVector = if (liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                contentDescription = null,
                modifier = Modifier.size(11.dp),
                tint = if (liked) colors.error else colors.onSurfaceVariant,
            )

            glyph != null -> FlGlyphIcon(glyph = glyph, size = 11.dp, tint = colors.onSurfaceVariant)
        }
        if (heart || glyph != null) Spacer(Modifier.width(3.dp))
        Text(
            text = text,
            fontSize = 11.sp,
            color = colors.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/** 谁刚关注了我：头像、名字与关注日期；右侧回关按钮贴近抖音列表样式。 */
@Composable
private fun FollowerRow(
    person: SocialPerson,
    busy: Boolean,
    onOpenProfile: () -> Unit,
    onToggleFollow: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val dayKey = BeijingTime.dayKey(person.since)
    val followedText = if (dayKey.isBlank()) {
        stringResource(Res.string.inter_followed_recent)
    } else {
        val month = dayKey.substring(5, 7).toIntOrNull() ?: 0
        val day = dayKey.substring(8, 10).toIntOrNull() ?: 0
        if (month == 0 || day == 0) {
            stringResource(Res.string.inter_followed_recent)
        } else {
            stringResource(Res.string.inter_followed_date, month, day)
        }
    }
    Column(modifier = Modifier.fillMaxWidth().background(colors.surface)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenProfile)
                .padding(horizontal = 16.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            InteractionAvatar(
                name = person.label,
                owner = person.id,
                size = 48.dp,
            )
            Spacer(Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = person.label,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (person.iFollow && person.followsMe) {
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = stringResource(Res.string.inter_mutual),
                            fontSize = 9.sp,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(colors.surfaceContainerHighest)
                                .padding(horizontal = 5.dp, vertical = 2.dp),
                            maxLines = 1,
                        )
                    }
                }
                Text(
                    text = followedText,
                    fontSize = 11.sp,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            Spacer(Modifier.width(10.dp))
            InteractionFollowButton(followed = person.iFollow, enabled = !busy, onClick = onToggleFollow)
            Spacer(Modifier.width(14.dp))
            FlGlyphIcon(glyph = FlGlyphs.chevronForward, size = 16.dp, tint = colors.outline)
        }
        InteractionDivider()
    }
}

/** 回关按钮：没关注是红底白字的「回关」，关注过是灰底的「已关注」，再点一次就是取关。 */
@Composable
private fun InteractionFollowButton(followed: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(if (followed) colors.surfaceContainerHighest else UnreadRed)
            .clickable(enabled = enabled, onClick = onClick)
            .width(76.dp)
            .height(28.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = stringResource(
                        if (followed) Res.string.inter_followed else Res.string.inter_follow_back,
                    ),
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (followed) colors.onSurfaceVariant else Color.White,
            maxLines = 1,
        )
    }
}

/**
 * 一个人头像：设过照片就是照片，没设过就是名字首字（判断在 [PersonAvatar] 里）。
 *
 * 照片按身份号从图床取：互动这一页每一行都有 `actorId`，所以别人的头像也能显示。
 */
@Composable
private fun InteractionAvatar(
    name: String,
    owner: String,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    PersonAvatar(
        name = name,
        owner = owner,
        size = size,
        modifier = modifier,
        background = colors.primary.copy(alpha = 0.15f),
        letterColor = colors.primary,
    )
}

/** 一行说明「没拿到列表」的灰字，摆在列表顶上。 */
@Composable
private fun InteractionErrorLine(text: String) {
    Text(
        text = text,
        fontSize = 10.sp,
        lineHeight = 13.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
    )
}

/** 空态：一句说清楚这里会长出什么。 */
@Composable
private fun InteractionEmptyNotice(title: String, hint: String) {
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 20.dp)) {
        Text(text = title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Text(
            text = hint,
            fontSize = 11.sp,
            lineHeight = 14.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

/** 列表末尾那一行转圈：还有下一页在后台读着。 */
@Composable
private fun InteractionLoadingMore() {
    Box(
        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
    }
}

/**
 * 列表滚到最后一行时才叫一次 [onEnd]，也就是「下一页值得问了」的那一刻。
 *
 * [enabled] 是调用方的「还有下一页、而且没有正在读」：已经拿全了的列表不该在每次重组时再问一次。
 */
@Composable
private fun InteractionEndlessScroll(state: LazyListState, enabled: Boolean, onEnd: () -> Unit) {
    val nearEnd by remember(state) {
        derivedStateOf {
            val info = state.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            info.totalItemsCount > 0 && last >= info.totalItemsCount - 2
        }
    }
    LaunchedEffect(nearEnd, enabled) {
        if (enabled && nearEnd) onEnd()
    }
}

/** 一行互动的动词：做了什么，落在什么上。 */
@Composable
private fun interactionActionOf(item: InboxItem): String = when (item.kind) {
    InboxKind.REPLY -> stringResource(Res.string.inter_kind_reply)
    InboxKind.PLAN_COMMENT -> stringResource(Res.string.inter_kind_plan_comment)
    InboxKind.COMMENT_HEART ->
        if (item.likes > 1) {
                    stringResource(Res.string.inter_kind_like_many, item.likes)
                } else {
                    stringResource(Res.string.inter_kind_like)
                }
    InboxKind.PLAN_HEART ->
        if (item.likes > 1) {
                    stringResource(Res.string.inter_kind_heart_many, item.likes)
                } else {
                    stringResource(Res.string.inter_kind_heart)
                }
    else -> stringResource(Res.string.inter_kind_generic)
}

/**
 * 时间那一格：按北京时间走 [BeijingTime.listStamp]（刚刚 / N分钟前 / HH:mm / 昨天 HH:mm / MM-dd）。
 *
 * 原来这里是把 `2026-11-22T19:20:33Z` 截到分钟、把 `T` 换成空格——直接显示 UTC，比北京时间早八小时。
 * 参考图那边是"昨天 20:09""周日"这种相对写法，名单越长，相对时间越好扫。
 */
@Composable
private fun interactionStampOf(createdAt: String): String = BeijingTime.listStampText(createdAt)

/**
 * 列表读空的两种原因分开说：没连上是网络的事，被拒绝是后端的事。
 *
 * 两句文案由调用方传进来：四个调用点都在 LaunchedEffect / 协程里，那里读不了 stringResource。
 */
private fun interactionErrorOf(
    reason: String?,
    network: Boolean,
    networkText: String,
    reasonFormat: String,
): String? = when {
    network -> networkText
    !reason.isNullOrBlank() -> reasonFormat.replace("%1\$s", reason)
    else -> null
}