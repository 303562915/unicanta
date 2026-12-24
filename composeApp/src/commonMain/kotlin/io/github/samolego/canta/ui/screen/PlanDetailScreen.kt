package io.github.samolego.canta.ui.screen

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlaylistAddCheck
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.ThumbUp as OutlinedThumbUp
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.samolego.canta.data.app.AppInfo
import io.github.samolego.canta.data.cache.ScreenCache
import io.github.samolego.canta.data.cache.stableMerge
import kotlinx.serialization.Serializable
import io.github.samolego.canta.data.community.CommunityPlan
import io.github.samolego.canta.data.community.Conversation
import io.github.samolego.canta.data.community.SocialRepository
import io.github.samolego.canta.data.community.PackageRank
import io.github.samolego.canta.data.community.AppNoteStore
import io.github.samolego.canta.data.community.BannedUsers
import io.github.samolego.canta.data.community.CommentOrder
import io.github.samolego.canta.data.community.CommentThread
import io.github.samolego.canta.data.community.COMMENT_KIND_PLAN
import io.github.samolego.canta.data.community.commentCacheAllowed
import io.github.samolego.canta.data.community.commentCacheViewerSegment
import io.github.samolego.canta.data.community.commentDiskCacheKeyFor
import io.github.samolego.canta.data.community.DeviceCoverage
import io.github.samolego.canta.data.community.FIRST_REPLY_BATCH
import io.github.samolego.canta.data.community.NEXT_REPLY_BATCH
import io.github.samolego.canta.data.community.NOTE_MAX_LENGTH
import io.github.samolego.canta.data.community.PlanComment
import io.github.samolego.canta.data.community.PlanRepository
import io.github.samolego.canta.data.community.inOrder
import io.github.samolego.canta.data.community.peopleSuffix
import io.github.samolego.canta.data.community.threadOf
import io.github.samolego.canta.data.community.withAnchorFirst
import io.github.samolego.canta.data.community.keyed
import io.github.samolego.canta.data.community.rankPackages
import io.github.samolego.canta.data.community.threads
import io.github.samolego.canta.data.community.updatedComment
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.plan_size_warning
import io.github.samolego.canta.generated.resources.delete
import io.github.samolego.canta.generated.resources.cancel
import io.github.samolego.canta.generated.resources.banned_hidden_body
import io.github.samolego.canta.generated.resources.banned_plan_title
import io.github.samolego.canta.generated.resources.plan_comment_send
import io.github.samolego.canta.generated.resources.plan_detail_missing
import io.github.samolego.canta.generated.resources.plan_detail_no_comments
import io.github.samolego.canta.generated.resources.plan_detail_no_rank
import io.github.samolego.canta.generated.resources.plan_detail_ranking_hint
import io.github.samolego.canta.generated.resources.ranking_marks
import io.github.samolego.canta.generated.resources.plan_detail_ranking_title
import io.github.samolego.canta.generated.resources.plan_detail_stats_comments
import io.github.samolego.canta.generated.resources.plan_detail_stats_packages
import io.github.samolego.canta.generated.resources.plan_detail_stats_votes
import io.github.samolego.canta.generated.resources.plan_detail_uploader
import io.github.samolego.canta.generated.resources.plan_upload_failed
import io.github.samolego.canta.generated.resources.plan_verified_chip
import io.github.samolego.canta.generated.resources.common_more
import io.github.samolego.canta.generated.resources.plan_ack
import io.github.samolego.canta.generated.resources.plan_ack_big
import io.github.samolego.canta.generated.resources.plan_add_note
import io.github.samolego.canta.generated.resources.plan_big_warning
import io.github.samolego.canta.generated.resources.plan_build_mismatch
import io.github.samolego.canta.generated.resources.plan_check_network_retry
import io.github.samolego.canta.generated.resources.plan_comments_error
import io.github.samolego.canta.generated.resources.plan_comments_tab
import io.github.samolego.canta.generated.resources.plan_comments_tab_plain
import io.github.samolego.canta.generated.resources.plan_comments_total
import io.github.samolego.canta.generated.resources.plan_confirm_big_title
import io.github.samolego.canta.generated.resources.plan_confirm_title
import io.github.samolego.canta.generated.resources.plan_copy_code
import io.github.samolego.canta.generated.resources.plan_danmaku_off
import io.github.samolego.canta.generated.resources.plan_danmaku_on
import io.github.samolego.canta.generated.resources.plan_danmaku_settings
import io.github.samolego.canta.generated.resources.plan_delete_comment
import io.github.samolego.canta.generated.resources.plan_delete_comment_body
import io.github.samolego.canta.generated.resources.plan_device_is
import io.github.samolego.canta.generated.resources.plan_disclaimer
import io.github.samolego.canta.generated.resources.plan_edit_note
import io.github.samolego.canta.generated.resources.plan_from
import io.github.samolego.canta.generated.resources.plan_loading
import io.github.samolego.canta.generated.resources.plan_match
import io.github.samolego.canta.generated.resources.plan_mine_chip
import io.github.samolego.canta.generated.resources.plan_mismatch
import io.github.samolego.canta.generated.resources.plan_no_device
import io.github.samolego.canta.generated.resources.plan_guide_close
import io.github.samolego.canta.generated.resources.plan_guide_compare
import io.github.samolego.canta.generated.resources.plan_guide_open
import io.github.samolego.canta.generated.resources.plan_guide_step1
import io.github.samolego.canta.generated.resources.plan_guide_step2
import io.github.samolego.canta.generated.resources.plan_guide_step3
import io.github.samolego.canta.generated.resources.plan_guide_title
import io.github.samolego.canta.generated.resources.plan_no_device_upload
import io.github.samolego.canta.generated.resources.plan_no_profile
import io.github.samolego.canta.generated.resources.plan_not_read
import io.github.samolego.canta.generated.resources.plan_note_example
import io.github.samolego.canta.generated.resources.plan_note_hint
import io.github.samolego.canta.generated.resources.plan_note_save_failed
import io.github.samolego.canta.generated.resources.plan_other_devices
import io.github.samolego.canta.generated.resources.plan_packages_count
import io.github.samolego.canta.generated.resources.plan_rom_mismatch_msg
import io.github.samolego.canta.generated.resources.plan_rom_mismatch_title
import io.github.samolego.canta.generated.resources.plan_search_empty
import io.github.samolego.canta.generated.resources.plan_search_match
import io.github.samolego.canta.generated.resources.plan_search_packages
import io.github.samolego.canta.generated.resources.plan_send_failed
import io.github.samolego.canta.generated.resources.plan_send_failed_hint
import io.github.samolego.canta.generated.resources.plan_share
import io.github.samolego.canta.generated.resources.plan_share_link
import io.github.samolego.canta.generated.resources.plan_shared
import io.github.samolego.canta.generated.resources.plan_status_critical
import io.github.samolego.canta.generated.resources.plan_status_risky
import io.github.samolego.canta.generated.resources.plan_status_safe
import io.github.samolego.canta.generated.resources.plan_status_unknown
import io.github.samolego.canta.generated.resources.plan_test_chip
import io.github.samolego.canta.generated.resources.plan_unknown_device
import io.github.samolego.canta.generated.resources.plan_use
import io.github.samolego.canta.generated.resources.plan_use_big
import io.github.samolego.canta.generated.resources.plan_use_plan
import io.github.samolego.canta.generated.resources.plan_write_comment
import io.github.samolego.canta.generated.resources.plan_wrong_device_msg
import io.github.samolego.canta.generated.resources.plan_wrong_device_title
import io.github.samolego.canta.generated.resources.save
import io.github.samolego.canta.ui.component.AppIconImage
import io.github.samolego.canta.ui.component.BannedNotice
import io.github.samolego.canta.ui.component.CommentOrderRow
import io.github.samolego.canta.ui.component.CommentComposer
import io.github.samolego.canta.ui.component.dismissInputOnTap
import io.github.samolego.canta.ui.component.PersonAvatar
import io.github.samolego.canta.ui.component.PlanDanmaku
import io.github.samolego.canta.ui.component.LikeBurstOverlay
import io.github.samolego.canta.ui.component.PackageSearchField
import io.github.samolego.canta.ui.component.rememberLikeBurstState
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.ui.component.ShareSheet
import io.github.samolego.canta.ui.component.ShareSheetChannel
import io.github.samolego.canta.ui.component.commentThreads
import io.github.samolego.canta.ui.component.CantaDialog
import io.github.samolego.canta.ui.component.CheckboxRow
import io.github.samolego.canta.ui.component.DanmakuLine
import io.github.samolego.canta.ui.component.DanmakuOrder
import io.github.samolego.canta.ui.component.DanmakuSettingsDialog
import io.github.samolego.canta.ui.component.DanmakuStyle
import io.github.samolego.canta.ui.component.DefaultDanmakuStyle
import io.github.samolego.canta.ui.component.WIDE_DIALOG_WIDTH
import io.github.samolego.canta.ui.fl.FlGlyphIcon
import io.github.samolego.canta.ui.fl.FlGlyphs
import io.github.samolego.canta.ui.fl.FlTopBarCompactHeight
import io.github.samolego.canta.util.DeviceIdentity
import io.github.samolego.canta.util.DeviceProfile
import io.github.samolego.canta.util.IdentitySetup
import io.github.samolego.canta.util.SafetyRules
import io.github.samolego.canta.util.SafetyStatus
import io.github.samolego.canta.util.SafetyVerdict
import io.github.samolego.canta.util.romLabelOf
import io.github.samolego.canta.util.rememberLikeSound
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.getString

/** Icon size of a package row: small enough to fit a plan of twenty packages on one screen. */
private val PACKAGE_ICON = 34.dp

/**
 * 点赞烟花的画布边长。比按钮（56dp）大得多：烟花要散到按钮外面才像烟花，
 * 而不是在按钮里原地冒个泡。它用 `layout` 报 0 尺寸，所以撑不动这一行。
 */
private val LIKE_BURST_SIZE = 190.dp

/**
 * The hero is first, followed by the packages' section title and its optional search field.
 */
private const val PACKAGE_SECTION_INDEX = 1
private const val PACKAGE_FILTER_INDEX = PACKAGE_SECTION_INDEX + 1

/**
 * 这一页的一屏快照，进程级存着（见 [ScreenCache]）：进来先把上一份画出来，网络回来再顶掉。
 *
 * 为什么需要它：`PlanDetailScreen` 每次被导航进来都是新的 Composable 实例，`remember` 跟着一起
 * 没了，于是「返回上一层再点进来」永远要重看一次「正在读取方案…」，而那一屏刚才明明就在屏幕上。
 *
 * 只放画一屏要用的只读数据：方案本身、它的包在本机型排行里的位置、评论、以及这套包在别的机器
 * 上被验证过的覆盖。**不放** `MutableState`、协程、回调、对话框开关——草稿、回复对象、删除确认、
 * 搜索框这些是这一屏自己的事，重新进来本该是干净的，缓存它们只会把上一回没做完的动作带回来。
 *
 * 四个字段捆成一份而不是四个槽位：它们来自同一次进入时的加载，分开存会出现「方案是新的、
 * 评论还是旧一版」这种半新半旧的一屏，而界面上这几段是上下挨着一起看的。
 */
@Serializable
private data class PlanDetailSnapshot(
    val plan: CommunityPlan,
    val ranking: Map<String, PackageRank>,
    val comments: List<PlanComment>,
    val coverage: List<DeviceCoverage>,
)

/**
 * 快照的键：带上方案编号与查看者，一个方案每人一格，不同方案、不同身份绝不互相顶。
 *
 * 评论里的 `liked` / `authorId` 是「谁在看」的答案，换号后不能拿上一个人的快照垫首帧。
 * 键的惯例见 [ScreenCache]：`"screen:<页面>:<编号>:<查看者>"`。
 */
private fun planDetailCacheKey(planId: Long, viewer: String, token: String): String? =
    if (!commentCacheAllowed(viewer, token)) null
    else "screen:plandetail:$planId:${commentCacheViewerSegment(viewer)}"

/**
 * 从「我的方案」等列表点进详情时，列表里已经拿到的那一条方案。
 *
 * 先给详情页垫上首帧，网络回来再替换；只留最近几条，不把整份列表常驻内存。
 */
internal object PlanDetailPrefill {
    private val pending = LinkedHashMap<Long, CommunityPlan>()

    fun put(plan: CommunityPlan) {
        pending.remove(plan.id)
        pending[plan.id] = plan
        while (pending.size > 8) {
            val oldest = pending.keys.firstOrNull() ?: break
            pending.remove(oldest)
        }
    }

    fun take(planId: Long): CommunityPlan? = pending.remove(planId)
}

/**
 * One community plan, opened from the plans list — or from a share code somebody pasted.
 *
 * The page answers the question the list only hints at: *does removing these packages work on a
 * phone like mine?* — so the plan's packages are shown in this model's own ranking, each with how
 * many likes it collected on the same model and ROM, next to what the device-aware rules say about
 * it. Nothing here is generic advice: a plan for another build is never served, so every number is
 * about this phone.
 *
 * Plans are only served for the caller's own model and ROM version, so the whole plan has to come
 * back from [PlanRepository.plansFor] instead of a dedicated by-id endpoint: [planId] selects it
 * out of that list, and a plan that is not in it (deleted, or for another build) is reported as
 * missing rather than guessed at.
 *
 * Who uploaded it is part of the answer, so the header shows the uploader's letter avatar next to
 * their number — and the comments below it are a thread: every comment can be answered, this
 * install can delete what it wrote, and the reply count says whether anyone came back.
 */
@Composable
fun PlanDetailScreen(
    planId: Long,
    repository: PlanRepository,
    profile: DeviceProfile?,
    onNavigateBack: () -> Unit,
    author: String = "",
    apps: List<AppInfo> = emptyList(),
    rules: SafetyRules? = null,
    /** Where this install keeps what it liked, so a like is still a like after a restart. */
    notes: AppNoteStore? = null,
    /** This install's identity number: what comments are recorded and deleted under. */
    owner: String = "",
    /** This install's secret, needed to delete a comment it wrote. */
    token: String = "",
    /** Opens one app's own page from a package row. */
    onOpenApp: (String) -> Unit = {},
    /** Selects the plan's packages on the app list and goes there. */
    onUsePlan: (List<String>) -> Unit = {},
    /** Shares this plan to the clipboard and, when provided, to a chat conversation. */
    onShare: (CommunityPlan) -> Unit = {},
    social: SocialRepository? = null,
    shareOwner: String = owner,
    onSendShare: suspend (CommunityPlan, Conversation) -> Boolean = { _, _ -> false },
    /** 分享菜单里的「复制」：方案没有可公开的网页地址，复制的是能被本应用识别的分享码。 */
    onCopyShareLink: (CommunityPlan) -> Unit = onShare,
    /**
     * The comment this page was opened on, from the inbox: its thread is put first and opened, so
     * "somebody answered you" leads to the answer rather than to the top of the page.
     */
    anchorCommentId: Long = 0L,
    /** Opens this uploader's own page; null when this install has no identity to open. */
    onOpenUploader: ((String) -> Unit)? = null,
    /** 卡片角上那条披带点下去要说的话：交给平台 toast，不接线就什么也不说。 */
    onMessage: (String) -> Unit = {},
    /**
     * 名字与头像设过了没有——没设过这一页的评论发不出去（见 [IdentitySetup]）。
     *
     * 默认 [IdentitySetup.UNSET] 即"没设过"：漏接的调用点宁可发不出去，也不收一条顶着 `#10000`
     * 的评论。上层传 `settingsViewModel.identitySetup`，改完名字当场放开。
     */
    setupGate: IdentitySetup = IdentitySetup.UNSET,
    /** 总库里带名字的条目（包名 → 名字）：本机没装的包拿它当显示名，不再只摆一串包名。 */
    libraryNames: Map<String, String> = emptyMap(),
    /** 新手指引里的「去看本机方案」：切到本机范围并回到「方案」页；null 时只显示步骤、不带按钮。 */
    onOpenOwnPlans: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()

    // 上一次进入这一页画出来的那一份：先画它，网络回来再顶掉（见 [PlanDetailSnapshot]）。
    val cacheKey = planDetailCacheKey(planId, owner, token)
    // 评论列表单独缓存：按查看者隔离（匿名单独一格），换号首帧不会读到旧 liked/作者态。
    val commentsCacheKey = commentDiskCacheKeyFor(COMMENT_KIND_PLAN, planId.toString(), owner, token)
    val cachedComments = remember(commentsCacheKey) {
        commentsCacheKey?.let { ScreenCache.get<List<PlanComment>>(it) }
    }
    val cached = remember(cacheKey) { cacheKey?.let { ScreenCache.get<PlanDetailSnapshot>(it) } }
    // 从列表点进来时列表里已经有这一条（[PlanDetailPrefill]）：先把它铺上，不用先等网络。
    val prefilled = remember(planId) { PlanDetailPrefill.take(planId) }
    val initialPlan = prefilled ?: cached?.plan
    val initialComments = cached?.comments?.takeIf { it.isNotEmpty() } ?: cachedComments.orEmpty()
    var plan by remember(planId) { mutableStateOf(initialPlan) }
    var ranking by remember(planId) { mutableStateOf(cached?.ranking.orEmpty()) }
    var comments by remember(planId, owner) { mutableStateOf(initialComments) }
    // 有缓存/预填就不挂 loading 骨架：那一屏刚才还在，再转一圈只会让人以为页面没进来。
    var loading by remember(planId) { mutableStateOf(initialPlan == null) }
    var draft by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var submitFailed by remember { mutableStateOf(false) }
    // Whether the sticker panel under the bar is open. It lives here rather than inside the bar
    // because the page is what knows a tap landed outside it.
    var pickerOpen by remember { mutableStateOf(false) }
    /** Why the last comment did not go through: the backend's own words, not "网络问题". */
    var sendError by remember { mutableStateOf<String?>(null) }
    /** Why the thread is empty, when it is empty because the call failed. */
    var loadError by remember { mutableStateOf<String?>(null) }
    var commentsUnavailable by remember(planId) { mutableStateOf(false) }
    var liked by remember { mutableStateOf(false) }
    /** The comment being answered; null while the composer writes a new one. */
    var replyTo by remember { mutableStateOf<PlanComment?>(null) }
    /** The comment the delete confirmation is about. */
    var pendingDelete by remember { mutableStateOf<PlanComment?>(null) }
    var sharing by remember { mutableStateOf(false) }
    /** Threads the reader opened with "展开 N 条回复", by their own key; see [threadKey]. */
    var expandedThreads by remember { mutableStateOf(setOf<Long>()) }
    /** How many answers each open thread shows; absent means the first batch. */
    var shownReplies by remember { mutableStateOf(mapOf<Long, Int>()) }
    /**
     * Comments this install put away with the broken heart: a personal hide, this session only —
     * nothing on the server changes, and the page forgets it on the way out.
     */
    var hiddenComments by remember { mutableStateOf(setOf<Long>()) }
    /**
     * The "use this plan" tap waiting for confirmation. Every plan is asked about, not only one for
     * another phone: what a plan proves is that somebody else's phone survived it, and that is a
     * claim the reader has to check against their own build before turning it into uninstalls.
     */
    var confirmUse by remember { mutableStateOf(false) }
    /**
     * How the comment threads are ordered. A reading preference, not a stored one: the page opens
     * on newest every time, because that is what "what did people say about this plan" means.
     */
    var order by remember { mutableStateOf(CommentOrder.NEWEST) }
    /** Whether the uploader is rewriting the plan's note; see [onEditNote]. */
    var editingNote by remember { mutableStateOf(false) }
    var noteDraft by remember { mutableStateOf("") }
    /**
     * The other phones this exact package set was reboot-proven on. Loaded with the plan, so the hero
     * can say "and four other builds" instead of only naming the uploader's.
     */
    var coverage by remember(planId) { mutableStateOf(cached?.coverage.orEmpty()) }
    /**
     * The package filter over the plan's own list. A plan can carry over a hundred packages, and
     * "is `com.miui.daemon` even in this one?" is the question the list is read for — the field
     * narrows the rows as it is typed, in the ranking's own order.
     */
    var searchOpen by remember(planId) { mutableStateOf(false) }
    var query by remember(planId) { mutableStateOf("") }
    /**
     * 卡片顶部那条评论弹幕开着没有。默认开着（要的就是点进来有动静），开关在顶栏搜索按钮左边：
     * 关掉之后卡片立刻回到原来那个高度，再打开也不重新拉评论——飘的还是手里这一批。
     *
     * 用 [rememberSaveable] 而不是 `remember`：转屏、被系统重建回来时，刚关掉的弹幕不该自己
     * 又冒出来。它不是一项全局设置，所以只记在这一次页面里，退出页面就回到默认的开。
     */
    var danmakuOn by rememberSaveable(planId) { mutableStateOf(true) }
    /**
     * 弹幕长什么样、飘多快（见 [DanmakuStyle]）。长按顶栏那个图标改的就是这三样。
     *
     * 拆成三个基本类型存，是为了让 [rememberSaveable] 直接认得它们——[DanmakuStyle] 是个 data
     * class，要存得自带 Saver，为三个数写一个 Saver 不划算。拼回来的那一份只在三者真的变了时重建。
     */
    var danmakuColor by rememberSaveable(planId) { mutableIntStateOf(DefaultDanmakuStyle.colorArgb) }
    var danmakuFontSize by rememberSaveable(planId) {
        mutableFloatStateOf(DefaultDanmakuStyle.fontSizeSp)
    }
    var danmakuSpeed by rememberSaveable(planId) {
        mutableFloatStateOf(DefaultDanmakuStyle.passSeconds)
    }
    // 排列方式存名字而不是枚举：rememberSaveable 认得 String，枚举要自带 Saver。
    var danmakuOrderName by rememberSaveable(planId) {
        mutableStateOf(DefaultDanmakuStyle.order.name)
    }
    val danmakuOrder = remember(danmakuOrderName) {
        DanmakuOrder.entries.firstOrNull { it.name == danmakuOrderName } ?: DanmakuOrder.MIXED
    }
    val danmakuStyle = remember(danmakuColor, danmakuFontSize, danmakuSpeed, danmakuOrder) {
        DanmakuStyle(
            colorArgb = danmakuColor,
            fontSizeSp = danmakuFontSize,
            passSeconds = danmakuSpeed,
            order = danmakuOrder,
        )
    }
    /** 弹幕设置面板开着没有；长按顶栏图标打开。 */
    var danmakuSettingsOpen by remember { mutableStateOf(false) }
    /** The scroll of the page's list: opening the filter scrolls the packages into view. */
    val listState = rememberLazyListState()

    // The install's own code (see DeviceIdentity): one stable name per phone, no account.
    val commentAuthor = author.ifEmpty { "u-anon" }

    /** Where this page's unsent comment is kept; see [AppNoteStore.draftOf]. */
    val draftKey = "plan:$planId"

    LaunchedEffect(planId) {
        // Something half-typed last time comes back rather than being lost: leaving the page to
        // check a package name is exactly when a comment gets interrupted.
        notes?.ensureReady()
        draft = notes?.draftOf(draftKey) ?: ""
    }

    // 方案票态：边缘带 token 读回来的 `myVote`（含导入的旧逐人票）是服务端真值，
    // 明确给出 true/false 时同步 liked 与 AppNoteStore；旧边缘/静态快照缺格（null）才退回本机记忆。
    LaunchedEffect(planId, plan?.myVote) {
        notes?.ensureReady()
        when (plan?.myVote) {
            true -> {
                liked = true
                notes?.markPlanLiked(planId)
            }
            false -> {
                liked = false
                notes?.markPlanUnliked(planId)
            }
            null -> liked = notes?.likedPlans?.value?.contains(planId) == true
        }
    }

    // Written back as it is typed, not on the way out: leaving through the system back gesture,
    // a call, or the app being killed all end the page without running anything of its own.
    LaunchedEffect(draft, draftKey) {
        notes?.setDraft(draftKey, draft)
    }

    LaunchedEffect(planId, profile, owner) {
        // 第一帧身份还是空串（PlanDetailRoute 在 LaunchedEffect 里读本地身份）：先等它读出来，
        // 否则会以空 owner 发一轮 planById + 匿名评论，key 一变又取消重来，白等一次网络往返。
        if (owner.isEmpty()) return@LaunchedEffect
        // 有缓存/预填就先把它们画着，只有真的什么都没有时才挂上 loading。
        if (plan == null) loading = true
        // 详情页只缺这一条方案：先单条读（边缘一条，命中就回来），不要为了排行先等全量快照。
        // 全量快照要翻页、过期时还要走图床/Pages/GitHub 几个 15 秒源，之前就是把整页按在加载态。
        var freshPlan = repository.planById(planId)
        var planOk = repository.lastError == null && !repository.lastFailureWasNetwork
        var all: List<CommunityPlan>? = null
        if (freshPlan == null) {
            // 单条没拿到（老后端没有单条路由、边缘缺行等）：退回按机型列表里找这一条。
            all = repository.plansFor(profile)
            val plansOk = repository.lastError == null && !repository.lastFailureWasNetwork
            // 排行只在真拿到列表时才换：`plansFor` 在 profile 还没读到（或平台没有）时直接返回空，
            // 那不是「这台机器没有排行」，照着它换就把缓存里的名次抹成一排「—」。
            if (plansOk && all.isNotEmpty()) ranking = rankPackages(all).keyed()
            freshPlan = all.firstOrNull { it.id == planId }
            planOk = plansOk
        }
        // 请求成功就按回答画，哪怕回答是「这个方案不在了」（那是真的被删了，缓存不该一直把它画着）；
        // 只有失败时才保留缓存里那一份——一次断网不该让屏幕上写着「方案不存在」，而它刚才还在。
        if (planOk) plan = freshPlan
        // 方案到手就先撤掉「正在读取方案…」：排行和评论（CF 评论读 503 时会回退 Supabase，很慢）
        // 不该把整页按在加载态；页面已经拿到方案，剩下两段回来再各自更新。
        loading = false
        // The viewer is sent with the read, not only with the tap: `liked` is a per-identity answer,
        // and without it every heart on the thread comes back empty and a like looks forgotten.
        val freshComments = repository.comments(planId, owner)
        val commentsOk = repository.lastError == null && !repository.lastFailureWasNetwork
        commentsUnavailable = !commentsOk
        if (commentsOk) {
            val merged = stableMerge(comments, freshComments) { it.id }
            if (merged !== comments) comments = merged
            commentsCacheKey?.let { ScreenCache.put(it, merged) }
            loadError = null
        } else {
            // 失败时保留屏幕上那份（第一次进来就是缓存）：把已经看到的评论清成「还没有评论」，
            // 是比转圈更错的信息。没缓存时评论为空，这一句正好由评论区下面那行说出来。
            loadError = repository.lastError
        }
        // 排行只决定包列表的先后，放到最后、不挡方案和评论：之前它在最前面同步等全量快照，
        // 用户看到的就是点进来一直「正在读取方案…」。
        if (all == null && freshPlan != null) {
            val loaded = repository.plansFor(profile)
            val plansOk = repository.lastError == null && !repository.lastFailureWasNetwork
            if (plansOk && loaded.isNotEmpty()) ranking = rankPackages(loaded).keyed()
        }
        // 别的机型验证过这套包没有：只影响头部的覆盖文案，放到最后，别和方案 / 评论抢网络。
        val coveragePackages = (if (planOk) freshPlan else plan)?.packages.orEmpty()
        if (coveragePackages.isEmpty()) {
            coverage = emptyList()
        } else {
            val freshCoverage = repository.deviceCoverage(coveragePackages)
            // 失败时保留缓存里那一份：把「还有另外两台验证过」抹成「没有别的机型」是凭空的结论。
            if (repository.lastError == null && !repository.lastFailureWasNetwork) coverage = freshCoverage
        }
        loading = false
    }

    // 这一屏每变一次（刷新回来、投了票、改了说明、点了赞）都写回缓存，下次进来先画它。
    // 写的就是「屏幕上现在这一份」：请求失败时它和屏幕一样没动，所以失败不会把缓存抹掉。
    LaunchedEffect(cacheKey, plan, ranking, comments, coverage) {
        val current = plan ?: return@LaunchedEffect
        val key = cacheKey ?: return@LaunchedEffect
        ScreenCache.put(key, PlanDetailSnapshot(current, ranking, comments, coverage))
    }

    val reloadComments: suspend () -> Unit = {
        val fresh = repository.comments(planId, owner)
        val commentsOk = repository.lastError == null && !repository.lastFailureWasNetwork
        commentsUnavailable = !commentsOk
        // 失败就留着页面上（和缓存里）那份：刚发出去的那条不能因为一次断网消失。
        if (commentsOk) {
            comments = fresh
            commentsCacheKey?.let { ScreenCache.put(it, fresh) }
        }
    }

    val sendComment: () -> Unit = {
        val body = draft.trim()
        // 名字/头像没设完：发送键已经是灰的，这里再挡一次（键盘回车也会走到这儿）。
        if (!setupGate.ready) {
            sendError = setupGate.refusal
            submitFailed = true
        } else if (body.isNotEmpty() && !sending) {
            scope.launch {
                sending = true
                val posted = repository.commentOnPlan(
                    planId = planId,
                    body = body,
                    author = commentAuthor,
                    authorId = owner,
                    replyTo = replyTo?.id ?: 0L,
                    deviceModel = profile?.displayModel.orEmpty(),
                    systemName = profile?.systemLabel().orEmpty(),
                    // Only an older backend needs the name: it stores no parent id, so the answer
                    // goes in as text that starts with who it answers.
                    replyToName = replyTo?.author.orEmpty(),
                )
                submitFailed = posted == null
                sendError = if (submitFailed) {
                    repository.lastError?.let { getString(Res.string.plan_send_failed, it) }
                ?: getString(Res.string.plan_send_failed_hint)
                } else {
                    null
                }
                if (!submitFailed) {
                    draft = ""
                    replyTo = null
                    reloadComments()
                }
                sending = false
            }
        }
    }

    val deleteComment: (PlanComment) -> Unit = { comment ->
        pendingDelete = comment
    }

    val hideComment: (Long) -> Unit = { key ->
        hiddenComments = if (key in hiddenComments) hiddenComments - key else hiddenComments + key
    }

    /**
     * The uploader rewriting the note: the one part of a plan that a week of use can improve, and
     * the only alternative was deleting the plan and losing its votes and comments with it.
     */
    val saveNote: (String) -> Unit = { text ->
        val current = plan
        scope.launch {
            if (current == null) return@launch
            editingNote = false
            val ok = repository.setNote(
                planId = planId,
                // The plan's own owner, or this install's identity on a backend that sends none.
                owner = current.owner.ifEmpty { owner },
                token = token,
                note = text.trim(),
            )
            if (ok) {
                plan = current.copy(note = text.trim())
                noteDraft = text.trim()
            } else {
                // The composer's own error line is the page's one place for "that call did not go
                // through", so a failed note is said there rather than in a second place.
                submitFailed = true
                sendError = getString(Res.string.plan_note_save_failed, repository.lastError ?: getString(Res.string.plan_check_network_retry))
            }
        }
    }

    val likeComment: (PlanComment) -> Unit = { comment ->
        if (comment.id > 0L) {
            val wanted = !comment.liked
            // The page answers the tap at once; the backend's count corrects it when it answers.
            comments = comments.updatedComment(comment.id) {
                it.copy(liked = wanted, likes = (it.likes + if (wanted) 1 else -1).coerceAtLeast(0))
            }
            scope.launch {
                val result = repository.likeComment(comment.id, owner, wanted)
                if (result != null) {
                    comments = comments.updatedComment(comment.id) {
                        it.copy(liked = result.liked, likes = result.likes)
                    }
                }
            }
        }
    }

    // 点一下投票，再点一下撤回。两边的失败都退回原状态：界面上的「已点赞」必须和后端那一行
    // 对得上，否则下次进来票数会莫名其妙地少一个或多一个。
    val vote: () -> Unit = {
        val current = plan
        if (current != null) {
            if (liked) {
                liked = false
                scope.launch {
                    notes?.markPlanUnliked(current.id)
                    val votes = repository.unvote(current.id, commentAuthor)
                    if (votes == null) {
                        liked = true
                        notes?.markPlanLiked(current.id)
                    } else {
                        plan = current.copy(votes = votes, myVote = false)
                    }
                }
            } else {
                liked = true
                scope.launch {
                    notes?.markPlanLiked(current.id)
                    val votes = repository.vote(current.id, commentAuthor)
                    if (votes == null) {
                        liked = false
                        notes?.markPlanUnliked(current.id)
                    } else {
                        plan = current.copy(votes = votes, myVote = true)
                    }
                }
            }
        }
    }

    if (editingNote) {
        CantaDialog(
            onDismissRequest = { editingNote = false },
            title = stringResource(Res.string.plan_edit_note),
            buttons = {
                TextButton(onClick = { editingNote = false }) { Text(stringResource(Res.string.cancel)) }
                TextButton(onClick = { saveNote(noteDraft) }) { Text(stringResource(Res.string.save)) }
            },
        ) {
            Text(
                text = stringResource(Res.string.plan_note_hint),
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            BasicTextField(
                value = noteDraft,
                onValueChange = { noteDraft = it.take(NOTE_MAX_LENGTH) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                textStyle = TextStyle(fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                maxLines = 6,
                decorationBox = { inner ->
                    if (noteDraft.isEmpty()) {
                        Text(
                            text = stringResource(Res.string.plan_note_example),
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.outline,
                        )
                    }
                    inner()
                },
            )
        }
    }

    // 抖音式底部分享面板：第一排复制 + 发送到会话，第二排占位渠道。
    if (sharing) {
        val sharedPlan = plan
        ShareSheet(
            onDismiss = { sharing = false },
            copyLabel = stringResource(Res.string.plan_copy_code),
            onCopy = { sharedPlan?.let { onCopyShareLink(it) } },
            repository = social,
            owner = shareOwner,
            doneHint = stringResource(Res.string.plan_shared),
            onSend = { target ->
                val p = sharedPlan
                if (p == null) false else onSendShare(p, target)
            },
            // 底部那排占位渠道：先摆出来，功能后面接。
            extraChannels = listOf(
                ShareSheetChannel("link", stringResource(Res.string.plan_share_link), Icons.Default.Link),
                ShareSheetChannel("more", stringResource(Res.string.common_more), Icons.Default.MoreHoriz),
            ),
        )
    }

    pendingDelete?.let { comment ->
        CantaDialog(
            onDismissRequest = { pendingDelete = null },
            title = stringResource(Res.string.plan_delete_comment),
            buttons = {
                TextButton(onClick = { pendingDelete = null }) { Text(stringResource(Res.string.cancel)) }
                TextButton(onClick = {
                    pendingDelete = null
                    scope.launch {
                        repository.deleteComment(comment.id, owner, token)
                        reloadComments()
                    }
                }) {
                    Text(stringResource(Res.string.delete), color = MaterialTheme.colorScheme.error)
                }
            },
        ) {
            Text(
                text = stringResource(Res.string.plan_delete_comment_body, comment.body.take(40)),
                fontSize = 12.sp,
            )
        }
    }

    Scaffold(
        // The title bar is not a Scaffold topBar: it floats over the content as a transparent
        // layer, so what scrolls up under it stays readable through it.
        bottomBar = {
            // The composer gives way to the search: a filter and a comment box are two different
            // things to do with the same page, and the bar at the foot can only be one of them. A
            // slim "评论" entry takes its place, so the way back is one tap and always visible.
            if (searchOpen) {
                CommentTabBar(
                    count = comments.size,
                    onOpen = {
                        searchOpen = false
                        query = ""
                    },
                )
            } else {
                CommentComposer(
                    draft = draft,
                    onDraftChange = { changed ->
                        draft = changed
                        if (submitFailed) submitFailed = false
                    },
                    onSend = sendComment,
                    replyToName = replyTo?.author.orEmpty(),
                    onCancelReply = { replyTo = null },
                    sending = sending,
                    failed = submitFailed,
                    sendLabel = stringResource(Res.string.plan_comment_send),
                    failLabel = sendError ?: stringResource(Res.string.plan_upload_failed),
                    pickerOpen = pickerOpen,
                    onPickerOpenChange = { pickerOpen = it },
                    gateHint = setupGate.prompt,
                )
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = padding.calculateBottomPadding())
                // 点页面空白：收表情面板 + 清焦点 + 收输入法，和评论页同一套。
                .dismissInputOnTap { pickerOpen = false },
        ) {
            val loaded = plan
            when {
                loading -> Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    // "…" alone gave no sign the page was working: the plan is a backend call and
                    // on a slow proxy it takes a while, so say what is being waited for.
                    Text(
                        text = stringResource(Res.string.plan_loading),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                loaded == null -> Box(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(Res.string.plan_detail_missing),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                else -> PlanDetailContent(
                    plan = loaded,
                    ranking = ranking,
                    apps = apps,
                    libraryNames = libraryNames,
                    onOpenOwnPlans = onOpenOwnPlans,
                    rules = rules,
                    profile = profile,
                    coverage = coverage,
                    query = query,
                    searchOpen = searchOpen,
                    listState = listState,
                    onQueryChange = { query = it },
                    // Closing drops the filter with the field: a narrowed list with nothing on
                    // screen saying why it is narrow is the one state this page must not keep.
                    onSearchClose = {
                        searchOpen = false
                        query = ""
                    },
                    onOpenUploader = onOpenUploader,
                    // 披带点下去那一句：页面只说内容，toast 由外层（CantaApp）递给平台。
                    onMessage = onMessage,
                    comments = comments,
                    loadError = loadError,
                    commentsUnavailable = commentsUnavailable,
                    me = commentAuthor,
                    liked = liked,
                    expandedThreads = expandedThreads,
                    shownReplies = shownReplies,
                    // One more batch, ten at a time; `take` on the thread's own list is what keeps
                    // the count from running past the end, so it needs no arithmetic here.
                    onShowMoreReplies = { key ->
                        shownReplies = shownReplies + (key to ((shownReplies[key] ?: FIRST_REPLY_BATCH) + NEXT_REPLY_BATCH))
                    },
                    onToggleThread = { key ->
                        // Closing drops the thread's place in the batches, so opening it again
                        // starts from the first three rather than from wherever it was left.
                        if (key in expandedThreads) shownReplies = shownReplies - key
                        expandedThreads = if (key in expandedThreads) expandedThreads - key else expandedThreads + key
                    },
                    onVote = vote,
                    onOpenApp = onOpenApp,
                    foreign = !loaded.matches(profile),
                    // Another model's plan is applied the same way — Canta does not block it — but the
                    // tap asks first, because nothing about it was proven on this phone.
                    onUsePlan = { confirmUse = true },
                    onReply = { comment ->
                        replyTo = comment
                        submitFailed = false
                    },
                    onDeleteComment = deleteComment,
                    onLikeComment = likeComment,
                    hiddenComments = hiddenComments,
                    onHideComment = hideComment,
                    order = order,
                    onOrderChange = { order = it },
                    anchorCommentId = anchorCommentId,
                    onEditNote = { currentNote ->
                        noteDraft = currentNote
                        editingNote = true
                    },
                    planId = planId,
                    owner = owner,
                    token = token,
                    loading = loading,
                    danmakuOn = danmakuOn,
                    danmakuStyle = danmakuStyle,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            // The floating title bar, drawn last so it sits over the scroll: a layer of nothing —
            // no background of its own — with the page's name and its way out.
            ScreenTopBar(
                onNavigateBack = onNavigateBack,
                title = "",
                height = FlTopBarCompactHeight,
                actions = {
                    plan?.let { current ->
                        // 弹幕开关：点一下开关，长按调颜色 / 大小 / 速度。图标亮着就是开着，暗下去
                        // 就是关掉了。放在搜索左边、贴着它，是为了让「这一页能怎么调」集中在同一撮
                        // ——分享、搜索都在这儿，读者要关弹幕时眼睛已经往这片区域找了。
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(percent = 50))
                                .combinedClickable(
                                    onClickLabel = stringResource(
            if (danmakuOn) Res.string.plan_danmaku_off else Res.string.plan_danmaku_on,
        ),
                                    onLongClickLabel = stringResource(Res.string.plan_danmaku_settings),
                                    onLongClick = { danmakuSettingsOpen = true },
                                    onClick = { danmakuOn = !danmakuOn },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Default.Subtitles,
                                contentDescription = null,
                                modifier = Modifier.size(17.dp),
                                tint = if (danmakuOn) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
                                },
                            )
                        }
                        IconButton(
                            onClick = {
                                searchOpen = !searchOpen
                                if (searchOpen) {
                                    // The sticker panel belongs to the composer, which steps out
                                    // while the filter is open: leaving it up would put a grid of
                                    // stickers under a box the reader is not writing in.
                                    pickerOpen = false
                                } else {
                                    query = ""
                                }
                            },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = stringResource(Res.string.plan_search_packages),
                                modifier = Modifier.size(17.dp),
                                tint = if (searchOpen) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            )
                        }
                        // The share glyph, not the clipboard one: what the button does is hand the
                        // plan to somebody else, and only the mechanism is a copy.
                        IconButton(
                            onClick = {
                                // 有聊天后端才弹会话选择；没有就退回复制分享码（接收方在本应用里粘贴能打开）。
                                if (social != null) sharing = true else onCopyShareLink(current)
                            },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Share,
                                contentDescription = stringResource(Res.string.plan_share),
                                modifier = Modifier.size(17.dp),
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                },
            )
        }
    }

    // 长按顶栏那个图标进来的弹幕设置：改完立刻生效——对话框后面的卡片还在飘，选颜色选大小的时候
    // 看得见结果。
    if (danmakuSettingsOpen) {
        DanmakuSettingsDialog(
            style = danmakuStyle,
            onStyleChange = { changed ->
                danmakuColor = changed.colorArgb
                danmakuFontSize = changed.fontSizeSp
                danmakuSpeed = changed.passSeconds
                danmakuOrderName = changed.order.name
            },
            onDismiss = { danmakuSettingsOpen = false },
        )
    }

    // The one place a plan becomes a selection on this phone: say whose phone it was proven on and
    // what this phone runs, then do exactly what the reader confirmed.
    if (confirmUse) {
        plan?.let { current ->
            PlanUseDialog(
                plan = current,
                profile = profile,
                onDismiss = { confirmUse = false },
                onConfirm = {
                    confirmUse = false
                    onUsePlan(current.packages)
                },
            )
        }
    }
}

/**
 * 一条方案超过这么多个包，就算「卸得太多」。
 *
 * 和「能不能开机」是两件事：这样的方案多半验证过能正常启动，可日常功能会被削掉一块——通知、
 * 拍照、支付、定位这类东西少一个包就少一样。页面在卡片角上挂一条披带说明，确认框也按这个数说话。
 */
private const val HEAVY_PLAN_PACKAGES = 90

/** How many packages a first try should carry: few enough to name the one that broke it. */
private const val FIRST_TRY_PACKAGES = 10

/**
 * 披带点下去说的那句话：先承认它验证过，再说它削掉了什么，最后给出怎么试。
 *
 * 不吓人也不打包票——它说的是「删得太多」这件事本身的代价，而不是这个方案有问题。
 */
@Composable
private fun heavyPlanNote(count: Int): String = stringResource(
    Res.string.plan_size_warning,
    count,
    FIRST_TRY_PACKAGES,
)

/**
 * 使用方案前的确认。
 *
 * 方案不是安全承诺——它只证明了别人那台手机重启后还在。所以这里不拦截，只把判断依据摊开：
 * 这张清单是在哪台机器上验的、本机跑的是什么、哪些对不上。机型/版本有出入、方案没标注机型，
 * 或者一次要卸一百个包，就得把话读进心里并勾选确认，按钮才点得下去。
 */
@Composable
private fun PlanUseDialog(
    plan: CommunityPlan,
    profile: DeviceProfile?,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var acknowledged by remember { mutableStateOf(false) }
    val big = plan.packages.size > HEAVY_PLAN_PACKAGES
    val unknownPlan = plan.model.isBlank()
    val modelSame = unknownPlan || profile == null ||
        plan.model.equals(profile.model, ignoreCase = true)
    val romSame = plan.rom.isBlank() || profile == null ||
        (plan.rom.equals(profile.rom, ignoreCase = true) && plan.romVersion == profile.romVersion)
    val buildSame = plan.sameBuild(profile)
    val mismatch = !modelSame || !romSame || !buildSame
    // Unknown counts as needing a confirmation: "nobody said" is not "it fits".
    val needsAck = mismatch || big || unknownPlan
    val planLabel = plan.deviceLabel.ifBlank { stringResource(Res.string.plan_no_device) }
    val thisLabel = profile?.shortLabel() ?: stringResource(Res.string.plan_not_read)

    CantaDialog(
        onDismissRequest = onDismiss,
        title = stringResource(
                if (big) Res.string.plan_confirm_big_title else Res.string.plan_confirm_title,
            ),
        widthFraction = WIDE_DIALOG_WIDTH,
        scrollable = true,
        buttons = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) }
            Button(
                onClick = { if (acknowledged || !needsAck) onConfirm() },
                enabled = acknowledged || !needsAck,
            ) {
                Text(
                stringResource(
                    if (big) Res.string.plan_use_big else Res.string.plan_use,
                    plan.packages.size,
                ),
            )
            }
        },
    ) {
        Text(
            text = stringResource(Res.string.plan_from, planLabel),
            fontSize = 12.sp,
            lineHeight = 17.sp,
            color = colors.onSurface,
        )
        Text(
            text = stringResource(Res.string.plan_device_is, thisLabel),
            fontSize = 12.sp,
            lineHeight = 17.sp,
            color = colors.onSurface,
            modifier = Modifier.padding(top = 3.dp),
        )
        // 一行判定，用颜色说话：对上不是"可以放心"，对不上也不是"一定出事"。
        val verdict = when {
            profile == null -> stringResource(Res.string.plan_no_profile)
            unknownPlan -> stringResource(Res.string.plan_unknown_device)
            !modelSame || !romSame -> stringResource(Res.string.plan_mismatch)
            !buildSame -> stringResource(
                Res.string.plan_build_mismatch,
                plan.romBuild,
                profile?.romBuild ?: stringResource(Res.string.plan_status_unknown),
            )
            else -> stringResource(Res.string.plan_match)
        }
        Text(
            text = verdict,
            fontSize = 12.sp,
            lineHeight = 17.sp,
            fontWeight = if (mismatch) FontWeight.SemiBold else FontWeight.Normal,
            color = if (mismatch) colors.error else colors.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
        Text(
            text = stringResource(Res.string.plan_disclaimer),
            fontSize = 12.sp,
            lineHeight = 17.sp,
            color = colors.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
        if (big) {
            Text(
                // 「删得太多会削掉日常功能」那句在卡片角上的披带里说过了，这里只留下这个框真正要
                // 问的问题：一次全卸下去，出问题时你没法知道是哪个包。
                text = stringResource(Res.string.plan_big_warning, plan.packages.size, FIRST_TRY_PACKAGES),
                fontSize = 12.sp,
                lineHeight = 17.sp,
                color = colors.error,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        if (needsAck) {
            CheckboxRow(
                checked = acknowledged,
                onCheckedChange = { acknowledged = it },
                label = if (big) {
                    stringResource(Res.string.plan_ack_big, plan.packages.size)
                } else {
                    stringResource(Res.string.plan_ack)
                },
                textStyle = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

/**
 * 新手指引：这张方案不是给这台手机（或不是这个系统版本）的。
 *
 * 只在「方案机型/系统」与本机对不上时自动出现：先淡入展开，再把三条步骤依次亮出来，
 * 教读者怎么到「方案」页把机型胶囊切到「本机」、挑自己的系统版本。
 * 「去看本机方案」由上层切好范围并回到「方案」页；没接就只给步骤。
 */
@Composable
private fun OwnDeviceGuide(
    plan: CommunityPlan,
    profile: DeviceProfile,
    onOpenOwnPlans: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    // 三条步骤依次亮出来：新手指引的「动画」就是让眼睛跟着走一遍。
    var revealed by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        for (i in 1..3) {
            delay(600L)
            revealed = i
        }
    }
    AnimatedVisibility(visible = shown, enter = fadeIn() + expandVertically()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(colors.primaryContainer)
                .padding(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(Res.string.plan_guide_title),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onPrimaryContainer,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss, modifier = Modifier.size(24.dp)) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(Res.string.plan_guide_close),
                        tint = colors.onPrimaryContainer,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Text(
                text = stringResource(
                    Res.string.plan_guide_compare,
                    plan.deviceLabel.ifBlank { stringResource(Res.string.plan_no_device) },
                    "${profile.displayModel} · ${profile.systemLabel()}",
                ),
                fontSize = 11.sp,
                lineHeight = 15.sp,
                color = colors.onPrimaryContainer,
                modifier = Modifier.padding(top = 2.dp),
            )
            val steps = listOf(
                Res.string.plan_guide_step1,
                Res.string.plan_guide_step2,
                Res.string.plan_guide_step3,
            )
            steps.forEachIndexed { index, text ->
                AnimatedVisibility(
                    visible = revealed > index,
                    enter = fadeIn() + slideInVertically { it / 3 },
                ) {
                    Row(modifier = Modifier.padding(top = 6.dp), verticalAlignment = Alignment.Top) {
                        Text(
                            text = "${index + 1}.",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.primary,
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(text),
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            color = colors.onPrimaryContainer,
                        )
                    }
                }
            }
            if (onOpenOwnPlans != null) {
                AnimatedVisibility(visible = revealed >= 3, enter = fadeIn()) {
                    Text(
                        text = stringResource(Res.string.plan_guide_open),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onPrimary,
                        modifier = Modifier
                            .padding(top = 10.dp)
                            .clip(RoundedCornerShape(percent = 50))
                            .background(colors.primary)
                            .clickable(onClick = onOpenOwnPlans)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
        }
    }
}

/** Header, the plan's packages *in this model's ranking*, and the comment thread. */
@Composable
private fun PlanDetailContent(
    plan: CommunityPlan,
    ranking: Map<String, PackageRank>,
    apps: List<AppInfo>,
    libraryNames: Map<String, String> = emptyMap(),
    onOpenOwnPlans: (() -> Unit)? = null,
    rules: SafetyRules?,
    profile: DeviceProfile?,
    /** True when the plan was proven on another model or build: the page says so, and asks first. */
    foreign: Boolean = false,
    /** The other phones this package set was proven on, most-proven first. */
    coverage: List<DeviceCoverage> = emptyList(),
    /** The package filter typed above the rows, and the handle that scrolls it into view. */
    query: String = "",
    /** True while the filter field is in the list, above the package rows. */
    searchOpen: Boolean = false,
    /** The page's own scroll, so opening the filter can bring it on screen wherever the reader is. */
    listState: LazyListState = rememberLazyListState(),
    onQueryChange: (String) -> Unit = {},
    onSearchClose: () -> Unit = {},
    /** Opens this uploader's own page; null when there is no identity to open. */
    onOpenUploader: ((String) -> Unit)? = null,
    /** 卡片角上那条披带点下去要说的话（见 [heavyPlanNote]）。 */
    onMessage: (String) -> Unit = {},
    comments: List<PlanComment>,
    loadError: String? = null,
    commentsUnavailable: Boolean = false,
    me: String,
    liked: Boolean,
    /** The comment threads the reader opened; the rest keep their answers behind "展开 N 条回复". */
    expandedThreads: Set<Long> = emptySet(),
    onToggleThread: (Long) -> Unit = {},
    /** How many answers each open thread shows; absent means the first batch. */
    shownReplies: Map<Long, Int> = emptyMap(),
    onShowMoreReplies: (Long) -> Unit = {},
    onVote: () -> Unit,
    onOpenApp: (String) -> Unit,
    onUsePlan: () -> Unit,
    onReply: (PlanComment) -> Unit,
    onDeleteComment: (PlanComment) -> Unit,
    onLikeComment: (PlanComment) -> Unit = {},
    /** Hide keys of the comments this install put away with the broken heart, this session only. */
    hiddenComments: Set<Long> = emptySet(),
    onHideComment: (Long) -> Unit = {},
    /** How the threads are ordered; see [CommentOrder]. */
    order: CommentOrder = CommentOrder.NEWEST,
    onOrderChange: (CommentOrder) -> Unit = {},
    /**
     * The comment this page was opened on, from a mention or a reply in the inbox. Its thread is put
     * first and opened, so the row the reader came for is the first thing under the title.
     */
    anchorCommentId: Long = 0L,
    /** The uploader's tap on "补一句说明 / 改说明"; null on a plan this install did not upload. */
    onEditNote: ((String) -> Unit)? = null,
    /** 这一页是谁的方案号：评论线程的缓存按它分格，缺了就把缓存那一格画错。 */
    planId: Long = 0L,
    owner: String = "",
    token: String = "",
    /** 首帧网络那批还没到：评论线程这时先画缓存里那一份，而不是画一个空。 */
    loading: Boolean = false,
    /** 卡片顶部那条评论弹幕开着没有；开关在页面顶栏。 */
    danmakuOn: Boolean = true,
    /** 弹幕的颜色、大小、速度；长按顶栏那个图标改。 */
    danmakuStyle: DanmakuStyle = DefaultDanmakuStyle,
    modifier: Modifier = Modifier,
) {
    val byPackage = remember(apps) { apps.associateBy { it.packageName } }
    // What this phone no longer has, the same answer the uninstall ranking paints red: a plan is a
    // list of things to remove, so the rows that already went have to be told apart on the page too.
    val removedPkgs = remember(apps) {
        apps.filter { it.isUninstalled }.mapTo(mutableSetOf()) { it.packageName }
    }
    val needle = query.trim()
    // Ranking order, not upload order: the point of the section is where each package stands here.
    // The filter narrows that order without re-sorting it: a filtered ranking is still a ranking.
    val ranked = remember(plan.packages, ranking, needle) {
        val ordered = plan.packages
            .map { pkg -> pkg to ranking[pkg] }
            .sortedWith(compareBy(nullsLast()) { (_, rank) -> rank?.rank })
        if (needle.isEmpty()) {
            ordered
        } else {
            ordered.filter { (pkg, _) -> pkg.contains(needle, ignoreCase = true) }
        }
    }
    val threads = remember(comments, order, anchorCommentId) {
        comments.threads().inOrder(order).withAnchorFirst(anchorCommentId)
    }
    // 从互动消息 / 我的评论点进来的那一条：它的线程由 [withAnchorFirst] 排到最前，这里负责
    // 把它的回复展开，并把整页滚到评论那一段——一百多个包的行会把评论压在屏幕外好几屏，
    // 只排到最前而不滚过去，等于什么都没做。
    //
    // effect 的 key 里带 [threads]：首帧评论还没到，`threads` 是空的，只在 [anchorCommentId]
    // 上跑一次的话永远找不到那一条（评论到货时 key 没变，effect 不会重跑），折叠也就一直合着。
    //
    // 滚动是**一次性**的（[anchorScrolled]）：[commentSectionIndex] 也在 key 里，因为包列表的
    // 排序会晚一步到货、索引会变；但要是每变一次就滚一次，之后打字过滤包、开关搜索框都会把页面
    // 拽回评论区，跟「滚到包过滤框」那个 effect 抢滚动。
    var anchorOpened by remember(anchorCommentId) { mutableStateOf(false) }
    var anchorScrolled by remember(anchorCommentId) { mutableStateOf(false) }
    // 闪光：哪一行（[flashId]）该亮，亮度从 [flash] 里读。0L 表示没有行在亮。
    var flashId by remember { mutableStateOf(0L) }
    val flash = remember { Animatable(0f) }
    // 评论头之前可能有这几块：hero(1)、段标题(1)、包过滤框(0/1)、过滤没命中的那行(0/1)、包行。
    val filterMissed = needle.isNotEmpty() && ranked.isEmpty()
    val commentSectionIndex = PACKAGE_FILTER_INDEX + (if (searchOpen) 1 else 0) +
        (if (filterMissed) 1 else 0) + ranked.size
    val scrollScope = rememberCoroutineScope()
    LaunchedEffect(anchorCommentId, threads, commentSectionIndex) {
        if (anchorCommentId <= 0L) return@LaunchedEffect
        if (!anchorOpened) {
            threads.threadOf(anchorCommentId)?.let { anchored ->
                anchorOpened = true
                // 「展开」只能按 threadKey 交回去（线程开合在页面那一层），所以先补一次展开。
                if (anchored.replies.isNotEmpty() && anchored.comment.id !in expandedThreads) {
                    onToggleThread(anchored.comment.id)
                }
            }
        }
        // 落点是锚点线程自己那一行，不是评论区头：`withAnchorFirst` 把它排到第一，所以目标就是
        // 评论区头的下一行。滚到评论区头的话，读者那条还压在标题下面半屏外。
        if (anchorOpened && !anchorScrolled) {
            anchorScrolled = true
            val targetIndex = (commentSectionIndex + 1).coerceAtLeast(0)
            listState.scrollToItem(targetIndex)
            // 再往屏幕中间挪一下：先滚到「第一行」，再按这一行此刻的位置补一段 scrollBy，
            // 让它落在竖直中间附近。用 scrollBy 而不是 scrollToItem(负偏移)，是因为负偏移
            // 在量测里会被夹回 0，补不回中间。
            val layout = listState.layoutInfo
            val row = layout.visibleItemsInfo.firstOrNull { it.index == targetIndex }
            val viewport = layout.viewportSize.height
            if (row != null && viewport > 0) {
                val delta = (row.offset + row.size / 2f) - viewport / 2f
                if (kotlin.math.abs(delta) > 1f) listState.scrollBy(delta)
            }
            flashId = anchorCommentId
        }
    }
    // 闪光单独一个 effect，只跟 [flashId] 走：滚动那个 effect 的 key 里有 [commentSectionIndex]，
    // 包列表晚一步到货会让它重跑；闪到一半被取消的话，那一行会永远停在半亮。
    LaunchedEffect(flashId) {
        if (flashId == 0L) return@LaunchedEffect
        repeat(2) {
            flash.animateTo(0.9f, tween(170))
            flash.animateTo(0f, tween(240))
        }
        flashId = 0L
    }
    // The uploader's current name (or the identity number before names were synced), in the form the
    // rest of the app shows: the plan card and this header must read the same.
    val uploaderName = plan.authorName
    // 上传者被封：这一页不显示方案内容，只留一句说明。列表里已经码住，从这里点进来（旧链接、
    // 收藏、消息里的跳转）也不能是唯一的例外。
    val bannedIds by BannedUsers.flow.collectAsState()
    val uploaderBanned = plan.owner.isNotBlank() && plan.owner.trim() in bannedIds
    // The content starts below the floating title bar but scrolls under it: this is where the bar
    // ends, not a wall it draws on.
    // The slim floating bar's height is exactly the content's top edge: the card starts where the
    // bar ends, with no gap to spare.
    val topSpace = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() +
        FlTopBarCompactHeight

    // Opening the filter brings it on screen: it lives in the list above the rows, so a reader who
    // is halfway down the page would otherwise tap the glyph and see nothing happen.
    LaunchedEffect(searchOpen) {
        if (searchOpen) listState.animateScrollToItem(PACKAGE_FILTER_INDEX)
    }

    // 新手指引关掉之后这次进入不再弹；换一条方案重新来。
    var guideDismissed by rememberSaveable(planId) { mutableStateOf(false) }

    // 上传者已封：整页内容（方案、包清单、评论、投票）一起收起来，只留这一块说明。
    if (uploaderBanned) {
        BannedNotice(
            modifier = Modifier
                .padding(top = topSpace, start = 12.dp, end = 12.dp)
                .fillMaxWidth(),
            title = stringResource(Res.string.banned_plan_title),
            body = stringResource(Res.string.banned_hidden_body),
        )
        return
    }

    LazyColumn(
        modifier = modifier,
        state = listState,
        contentPadding = PaddingValues(top = topSpace, bottom = 16.dp),
    ) {
        item {
            PlanHero(                plan = plan,
                uploaderName = uploaderName,
                me = me,
                liked = liked,
                foreign = foreign,
                profile = profile,
                onVote = onVote,
                onUsePlan = onUsePlan,
                onJumpToPackages = {
                    scrollScope.launch { listState.animateScrollToItem(PACKAGE_SECTION_INDEX) }
                },
                onJumpToComments = {
                    scrollScope.launch { listState.animateScrollToItem(commentSectionIndex) }
                },
                coverage = coverage,
                onOpenUploader = onOpenUploader,
                onEditNote = onEditNote,
                onMessage = onMessage,
                // 弹幕飘的是评论正文，一级和它下面的回复都在里面（见 [danmakuRows]）；作者名不飘
                // ——弹幕是「这里有人在说话」的动静，不是一份带署名的目录。回复前面挂一个「↳」，
                // 读得出这是回上面那句的，但滚法和其他弹幕完全一样。
                danmaku = remember(comments, danmakuStyle.order) {
                    danmakuRows(comments, danmakuStyle.order)
                },
                danmakuOn = danmakuOn,
                danmakuStyle = danmakuStyle,
            )
        }

        // 新手指引：这个方案不是给本机的机型 / 系统版本的 → 自动滑出一张带步骤动画的卡，
        // 教读者怎么把「方案」页切到本机、挑自己的系统版本。
        if (profile != null && !guideDismissed && (foreign || !plan.sameBuild(profile))) {
            item(key = "own-device-guide") {
                OwnDeviceGuide(
                    plan = plan,
                    profile = profile,
                    onOpenOwnPlans = onOpenOwnPlans,
                    onDismiss = { guideDismissed = true },
                )
            }
        }

        item {
            SectionTitle(
                title = stringResource(Res.string.plan_detail_ranking_title),
                // With a filter on, the subtitle is the answer it just gave: how many of the plan's
                // packages survived the needle, so an empty stretch of page still says why.
                subtitle = if (needle.isEmpty()) {
                    stringResource(
                        Res.string.plan_detail_ranking_hint,
                        profile?.displayModel ?: "-",
                    )
                } else {
                    stringResource(Res.string.plan_search_match, ranked.size, plan.packages.size, needle)
                },
            )
        }
        if (searchOpen) {
            // Above the rows, where the packages are: the filter is about them, so it sits with
            // them instead of floating over the plan's header.
            item(key = "package-filter") {
                PackageSearchField(
                    query = query,
                    onQueryChange = onQueryChange,
                    onClose = onSearchClose,
                )
            }
        }
        if (needle.isNotEmpty() && ranked.isEmpty()) {
            item(key = "package-filter-empty") {
                Text(
                    text = stringResource(Res.string.plan_search_empty, needle, plan.packages.size),
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
        items(ranked, key = { pair -> pair.first }) { (pkg, rank) ->
            PackageRankRow(
                pkg = pkg,
                rank = rank,
                app = byPackage[pkg],
                fallbackName = libraryNames[pkg].orEmpty(),
                verdict = rules?.verdict(pkg, profile),
                removed = pkg in removedPkgs,
                onClick = { onOpenApp(pkg) },
            )
        }

        // The count and the order switcher share one line: both answer "what am I looking at",
        // and two stacked headers above the same list cost a whole row for nothing.
        item(key = "comment-order") {
            CommentSectionHeader(
                count = comments.size,
                order = order,
                onOrderChange = onOrderChange,
                showOrder = comments.isNotEmpty(),
            )
        }
        if (comments.isEmpty() || commentsUnavailable) {
            item {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    if (comments.isEmpty() && !commentsUnavailable) {
                        Text(
                            text = stringResource(Res.string.plan_detail_no_comments),
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (commentsUnavailable) {
                        Text(
                            text = stringResource(Res.string.plan_detail_no_comments),
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    loadError?.let { reason ->
                        Text(
                            text = stringResource(Res.string.plan_comments_error, reason),
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(top = 3.dp),
                        )
                    }
                }
            }
        }
        commentThreads(
            threads = threads,
            me = me,
            // The uploader's own comments carry the red "作者" badge, matched on the identity
            // number; their number-shaped name is the fallback for rows written before it existed.
            authorId = plan.owner,
            authorName = uploaderName,
            expanded = expandedThreads,
            shownReplies = shownReplies,
            onShowMoreReplies = onShowMoreReplies,
            onToggleThread = onToggleThread,
            onReply = onReply,
            onDelete = onDeleteComment,
            onLike = onLikeComment,
            hidden = hiddenComments,
            onHide = onHideComment,
            highlightId = flashId,
            highlight = flash.value,
            // 评论头像进作者主页。这一页本来就有「看上传者主页」的入口（onOpenUploader），
            // 头像走的是同一条路：不给就维持原来的不可点。
            onOpenProfile = { comment -> onOpenUploader?.invoke(comment.authorId) },
            // 让评论线程也认领自己这一格：首帧网络那批还没到（loading）时，先拿上一次画过的垫上。
            cacheKind = COMMENT_KIND_PLAN,
            cacheTarget = planId.toString(),
            cacheViewer = owner,
            cacheToken = token,
            loading = loading,
        )
    }
}

/**
 * 覆盖列表去掉上传者自己那台。
 *
 * 卡片上已经有一行说「这条是在哪台机器上验的」，而 `plan_device_coverage` 是按同一套包的分组
 * 计数，上传者本人的那次当然也在里面——不剔掉的话，同一个机型在同一张卡上出现两次，读起来像
 * 「还有一台和你一样的机器也验过」，其实那就是它自己。
 *
 * 判定的口径与后端那几列一致：机型（零售编号）+ ROM + 主版本 + 构建。同一台机器的另一个构建
 * 是另一次验证（一年几个构建，包清单会变），所以构建对不上就留下来。
 */
private fun otherDevices(
    coverage: List<DeviceCoverage>,
    plan: CommunityPlan,
): List<DeviceCoverage> = coverage.filterNot { device ->
    // 老方案没有机型列，那时谈不上「和上面那台一样」，就一个也不剔。
    if (plan.model.isBlank()) return@filterNot false
    if (!device.model.equals(plan.model, ignoreCase = true)) return@filterNot false
    // 机型对上、ROM 却不知道：只能按「同一台」处理，宁可少一行也不重复同一台机器。
    if (plan.rom.isBlank() || device.rom.isBlank()) return@filterNot true
    if (!device.rom.equals(plan.rom, ignoreCase = true)) return@filterNot false
    if (device.romVersion != plan.romVersion) return@filterNot false
    // 构建：任何一边不知道就当同一台；两边都有且不同，那是这台机器的另一次验证，留着。
    plan.romBuild.isBlank() || device.romBuild.isBlank() ||
        device.romBuild.equals(plan.romBuild, ignoreCase = true)
}

/**
 * What the plan is: who uploaded it, the title, whether it was reboot-proven, the device the plan
 * was proven on — the uploader's, never the reader's — and the three numbers people judge plans by.
 *
 * The card reads like an editorial header, not a poster: a strict left edge carries everything —
 * who wrote it on top as a quiet eyebrow, the title as the loudest line under it, then the chips,
 * the note, and the numbers. Nothing is centred, because centred type in a card this full turns
 * every line into its own little island and buries the order the reader needs.
 */
/**
 * 弹幕池：一级评论和它们下面的回复按 [order] 排列，一层不变的是「回复头上挂 ↳」。
 *
 * 三种排法都在长按面板里让读者自己选（[DanmakuOrder]）：
 * - [DanmakuOrder.MIXED]（默认）：一级一条、回复一条，交替往外取，屏幕上同时看得到两种；
 * - [DanmakuOrder.THREADED]：每条一级后面紧跟它自己的回复，像读楼层；
 * - [DanmakuOrder.GROUPED]：一级全排在前面，回复排在后面。
 *
 * 每条都带上自己的赞数，并且标出「这批里点赞最多的是哪些」（并列的算同一条，见 [DanmakuLine]）：
 * 弹幕层据此给它们换金色、加粗、在尾巴上挂赞数。
 */
private fun danmakuRows(comments: List<PlanComment>, order: DanmakuOrder): List<DanmakuLine> {
    if (comments.isEmpty()) return emptyList()
    // 这批里最高的赞数；0 表示一条赞都没有，那就谁都不算「最多」——全屏金色等于没有区分。
    val best = comments.maxOf { it.likes }
    fun line(text: String, likes: Int): DanmakuLine =
        DanmakuLine(text = text, likes = likes, top = likes > 0 && likes >= best)
    fun replyText(thread: CommentThread, answer: PlanComment): String {
        val to = thread.markerFor(answer)
        return if (to.isNotEmpty()) "↳ 回 @$to：${answer.body}" else "↳ ${answer.body}"
    }

    val threads = comments.threads()
    val starters = threads.map { line(it.comment.body, it.comment.likes) }
    val answers = threads.flatMap { thread ->
        thread.replies.map { answer -> line(replyText(thread, answer), answer.likes) }
    }

    return when (order) {
        DanmakuOrder.MIXED -> interleave(starters, answers)

        DanmakuOrder.THREADED -> buildList {
            threads.forEach { thread ->
                add(line(thread.comment.body, thread.comment.likes))
                thread.replies.forEach { answer ->
                    add(line(replyText(thread, answer), answer.likes))
                }
            }
        }

        DanmakuOrder.GROUPED -> starters + answers
    }
}

/** 两份清单交替着取：一级一条、回复一条；某一边取完，另一边的剩下顺次接上。 */
private fun interleave(first: List<DanmakuLine>, second: List<DanmakuLine>): List<DanmakuLine> {
    val out = ArrayList<DanmakuLine>(first.size + second.size)
    var i = 0
    var j = 0
    while (i < first.size || j < second.size) {
        if (i < first.size) out += first[i++]
        if (j < second.size) out += second[j++]
    }
    return out
}

@Composable
private fun PlanHero(
    plan: CommunityPlan,
    uploaderName: String,
    me: String,
    liked: Boolean,
    foreign: Boolean,
    /** The reader's own phone: only used to say when the plan was proven on another build. */
    profile: DeviceProfile? = null,
    onVote: () -> Unit,
    onUsePlan: () -> Unit,
    onJumpToPackages: () -> Unit,
    onJumpToComments: () -> Unit,
    /** The other phones this package set was proven on, most-proven first; empty when unknown. */
    coverage: List<DeviceCoverage> = emptyList(),
    /** Opens this uploader's own page; null when there is no identity to open. */
    onOpenUploader: ((String) -> Unit)? = null,
    /** Only offered to the uploader: rewriting somebody else's note is what [saveNote] refuses.
     *  Handed the note as it stands, so the editor opens with the current text in it. */
    onEditNote: ((String) -> Unit)? = null,
    /** 角上那条披带点下去要说的话；toast 由页面那一层负责，这里只说内容。 */
    onMessage: (String) -> Unit = {},
    /** 下面那些评论的正文，一句一条：卡片上飘的就是它们。 */
    danmaku: List<DanmakuLine> = emptyList(),
    /** 弹幕开着没有（开关在顶栏，默认开）。 */
    danmakuOn: Boolean = true,
    /** 弹幕的颜色、大小、速度：顶栏那个图标长按进来的面板改的就是它。 */
    danmakuStyle: DanmakuStyle = DefaultDanmakuStyle,
) {
    val colors = MaterialTheme.colorScheme
    val mine = plan.owner.isNotEmpty() && me.isNotEmpty() && plan.owner == me
    // 这一条要卸多少包：超过阈值就在角上挂披带（见 [HEAVY_PLAN_PACKAGES]）。
    val heavy = plan.packages.size > HEAVY_PLAN_PACKAGES
    // The block is a card, not a band: it keeps a margin from the page edge and from the bar above,
    // so the top of the page stays the plain surface the floating title bar sits over, and its
    // corners are rounded like every other card in the app.
    //
    // 外面这层 Box 只为一件事存在：让披带能盖在卡片上。披带自己套在一个 `matchParentSize()` 的
    // 圆角裁切框里，所以它只在卡片轮廓内可见，越过圆角的部分跟卡片一起被裁掉——和卡片长在
    // 一起，而不是贴上去的一张纸。
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp),
    ) {
        Surface(
            color = colors.primaryContainer,
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 15.dp, vertical = 14.dp),
            ) {
                // Who wrote it: a plan is advice from a person on the same phone, and the avatar is the
                // first character of that person's name, like everywhere else. The name leads the line;
                // the badge, if there is one, stands at the end of it. Tapping it opens the uploader's
                // other plans, which is the next question after one of them worked.
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .then(
                            if (onOpenUploader != null) {
                                Modifier.clickable { onOpenUploader(plan.owner) }
                            } else {
                                Modifier
                            }
                        ),
                ) {
                    PersonAvatar(
                        name = uploaderName,
                        // 方案带着上传者的身份号：设过头像就显示照片，没设过是名字首字。
                        owner = plan.owner,
                        size = 34.dp,
                        background = colors.primary,
                        // 首字压在 primary 上：用 onPrimary 才和改之前那一版一样清楚（深色主题尤其）。
                        letterColor = colors.onPrimary,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(Res.string.plan_detail_uploader, uploaderName),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onPrimaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    // The date rides the uploader's line instead of owning one: on the card's own
                    // surface a standalone "2026-11-21" cost a whole row and read like a second title.
                    // Hidden when the field is empty: a spacer plus an empty text is a blank gap that
                    // looks like the card forgot to load something.
                    if (plan.rebootedAt.isNotBlank()) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = plan.rebootedAt.take(10),
                            fontSize = 9.sp,
                            color = colors.onPrimaryContainer.copy(alpha = 0.65f),
                            maxLines = 1,
                        )
                    }
                    if (mine) {
                        Spacer(Modifier.width(6.dp))
                        Chip(label = stringResource(Res.string.plan_mine_chip), color = colors.primary)
                    }
                    // 右上角那条披带就压在这一行的右边：这一行是小字、又刚好落在角上，给它让出三十见方，
                    // 否则日期和「我的方案」会被那条红带子压掉一半。
                    if (heavy) Spacer(Modifier.width(30.dp))
                }

                Spacer(Modifier.height(10.dp))
                Text(
                    text = plan.title,
                    fontSize = 18.sp,
                    lineHeight = 23.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.onPrimaryContainer,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(7.dp))
                // 两句话并成一行：一个是「这条是怎么验的」（重启验证是 Canta 自己跑的，不是上传者的
                // 自称），一个是「在哪台机器上验的」。它们本来就是同一条信息的两个半句，各自占一行的
                // 时候，读起来像两个小标题，而真正要读的是下面那段说明。
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(
                if (plan.isTest) Res.string.plan_test_chip else Res.string.plan_verified_chip,
            ),
                        fontSize = 9.sp,
                        lineHeight = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (plan.isTest) colors.onTertiary else colors.onPrimary,
                        modifier = Modifier
                            .background(
                                color = if (plan.isTest) colors.tertiary else colors.primary,
                                shape = RoundedCornerShape(4.dp),
                            )
                            .padding(horizontal = 5.dp, vertical = 2.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = plan.deviceLabel.ifBlank { stringResource(Res.string.plan_no_device_upload) },
                        fontSize = 10.sp,
                        lineHeight = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onPrimaryContainer.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (plan.note.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = plan.note,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        color = colors.onPrimaryContainer,
                    )
                }
                // The other phones, when there are any: one device line says who wrote this, this says
                // whether anybody else lived with it. 上传者自己那台已经在那行上说过了，这里剔掉
                // （见 [otherDevices]）；剔完什么都不剩就整段不画，一个没人跟进的方案还是原来那样安静。
                val others = otherDevices(coverage, plan)
                if (others.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(Res.string.plan_other_devices, others.size),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onPrimaryContainer.copy(alpha = 0.75f),
                    )
                    others.forEach { device ->
                        Text(
                            text = device.buildLabel +
                                // Same line as the model chips: a count that is not a crowd (see
                                // peopleSuffix) is noise on a line that is already one phone long.
                                peopleSuffix(device.verified),
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            color = colors.onPrimaryContainer.copy(alpha = 0.9f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
                // The uploader's own tap: a note written a week after the plan, once use has shown what
                // the upload could not. Shown even with an empty note — that is the case it is for.
                if (mine && onEditNote != null) {
                    val edit = onEditNote
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(
                if (plan.note.isEmpty()) Res.string.plan_add_note else Res.string.plan_edit_note,
            ),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.onPrimaryContainer.copy(alpha = 0.10f))
                            .clickable { edit(plan.note) }
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                    )
                }

                if (foreign) {
                    PlanWarning(
                        title = stringResource(Res.string.plan_wrong_device_title),
                        message = stringResource(Res.string.plan_wrong_device_msg),
                    )
                } else if (profile != null && !plan.sameBuild(profile)) {
                    PlanWarning(
                        title = stringResource(Res.string.plan_rom_mismatch_title),
                        message = stringResource(
                        Res.string.plan_rom_mismatch_msg,
                        romLabelOf(plan.rom, plan.romVersion, plan.romBuild),
                        romLabelOf(profile.rom, profile.romVersion, profile.romBuild),
                    ),
                    )
                }
                Row(
                    modifier = Modifier
                        .padding(top = 10.dp)
                        .fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(percent = 50))
                            .background(colors.primary)
                            .clickable(onClick = onUsePlan)
                            .padding(horizontal = 13.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlaylistAddCheck,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = colors.onPrimary,
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = stringResource(Res.string.plan_use_plan),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onPrimary,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    VoteAction(liked = liked, votes = plan.votes, onVote = onVote)
                    PlanCount(
                        icon = Icons.Outlined.Inventory2,
                        label = stringResource(Res.string.plan_detail_stats_packages),
                        count = plan.packages.size,
                        color = colors.onPrimaryContainer,
                        modifier = Modifier.planCountButton(onClick = onJumpToPackages),
                    )
                    PlanCount(
                        icon = Icons.Outlined.ChatBubbleOutline,
                        label = stringResource(Res.string.plan_detail_stats_comments),
                        count = plan.comments,
                        color = colors.onPrimaryContainer,
                        modifier = Modifier.planCountButton(onClick = onJumpToComments),
                    )
                }
            }
        }
        // 弹幕盖在整张卡片上：画在 Surface 之后，所以压在正文上面；尺寸用 matchParentSize，
        // 卡片多高它就多高，卡片不会因为它长出一条带子。裁到卡片那个圆角里，越过圆角和边缘的
        // 部分跟卡片一起被吃掉，看着才是从卡片边缘冒出来、而不是一张浮贴上去的纸。
        //
        // 从这里进来而不是在卡片里面：这一层和卡片一样宽，弹幕从它的右边缘外起步，也就是从屏幕
        // 右边往左走，横跨整个蓝色区域。
        if (danmakuOn && danmaku.isNotEmpty()) {
            PlanDanmaku(
                lines = danmaku,
                style = danmakuStyle,
                modifier = Modifier
                    .matchParentSize()
                    .clip(RoundedCornerShape(20.dp)),
            )
        }
        // 卸得太多的披带，压在卡片右上角（裁切框见上面那个 Box）。
        val heavyNote = heavyPlanNote(plan.packages.size)
        if (heavy) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .clip(RoundedCornerShape(20.dp)),
            ) {
                CornerSash(
                    count = plan.packages.size,
                    onClick = { onMessage(heavyNote) },
                )
            }
        }
    }
}

/**
 * 右上角那条「卸得太多」的披带：斜着压在卡片角上，字跟着走。
 *
 * 它不是拦截，也不是第二个按钮——点一下只说一句为什么，看完继续用不用还是自己的事。尺寸按
 * 六十四见方的角算：一条九十长、十六厚的带子绕自己的中心转四十五度，再往角的方向推，于是它从
 * 卡片的上边缘进、从右边缘出，正好把角盖住；越过圆角和边缘的部分由卡片那层裁切吃掉。
 */
@Composable
private fun BoxScope.CornerSash(count: Int, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .align(Alignment.TopEnd)
            // 带子自己的中心落在「离右边 15、离顶边 15」那个点上：转完之后两条边正好从上边缘和
            // 右边缘穿出去，角被盖住一截，字落在卡片里面。
            .offset(x = 30.dp, y = 7.dp)
            .rotate(45f)
            .width(90.dp)
            .height(16.dp)
            .background(colors.error)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = stringResource(Res.string.plan_packages_count, count),
            fontSize = 8.sp,
            lineHeight = 9.sp,
            fontWeight = FontWeight.Bold,
            color = colors.onError,
            maxLines = 1,
        )
    }
}

@Composable
private fun PlanWarning(title: String, message: String) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .padding(top = 12.dp)
            .fillMaxWidth()
            .background(colors.error.copy(alpha = 0.10f), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(Icons.Default.Warning, null, Modifier.size(14.dp), tint = colors.error)
        Spacer(Modifier.width(7.dp))
        Column {
            Text(title, color = colors.error, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(
                text = message,
                color = colors.onPrimaryContainer.copy(alpha = 0.8f),
                fontSize = 10.sp,
                lineHeight = 14.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
private fun PlanCount(
    icon: ImageVector,
    label: String,
    count: Int,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = label, modifier = Modifier.size(15.dp), tint = color)
        Spacer(Modifier.width(4.dp))
        Text(count.toString(), color = color, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun VoteAction(liked: Boolean, votes: Int, onVote: () -> Unit) {
    val scale = remember { Animatable(1f) }
    val burst = rememberLikeBurstState()
    val scope = rememberCoroutineScope()
    var animationRequest by remember { mutableIntStateOf(0) }
    val sound = rememberLikeSound()
    val colors = MaterialTheme.colorScheme

    // 图标本身：按下缩一点，随后两级弹回。慢一点、弹得久一点，手感才像「按到了」。
    LaunchedEffect(animationRequest) {
        if (animationRequest == 0) return@LaunchedEffect
        scale.snapTo(0.78f)
        scale.animateTo(1.16f, spring(dampingRatio = 0.36f, stiffness = 420f))
        scale.animateTo(1f, spring(dampingRatio = 0.62f, stiffness = 300f))
    }

    // 外层不裁切：礼花要画到按钮外面去，裁了就只能看见按钮里那一小块。
    Box(contentAlignment = Alignment.Center) {
        LikeBurstOverlay(burst, LIKE_BURST_SIZE)
        // 点击区、涟漪、按压态都只属于这一层：裁成圆之后涟漪不会再画出灰色方块。
        Box(
            modifier = Modifier
                .sizeIn(minWidth = 56.dp, minHeight = 56.dp)
                .clip(RoundedCornerShape(percent = 50))
                .clickable(role = Role.Button) {
                    // 只在「变成本机点过赞」的那一下放礼花、响一声；取消点赞只回弹一下，
                    // 庆祝是给投票的，不是给撤票的。
                    if (!liked) {
                        scope.launch { burst.play() }
                        sound.play()
                    }
                    animationRequest++
                    onVote()
                },
            contentAlignment = Alignment.Center,
        ) {
            PlanCount(
                icon = if (liked) Icons.Filled.ThumbUp else Icons.Outlined.OutlinedThumbUp,
                label = stringResource(Res.string.plan_detail_stats_votes),
                count = votes,
                color = if (liked) colors.primary else colors.onPrimaryContainer,
                modifier = Modifier.graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                },
            )
        }
    }
}

private fun Modifier.planCountButton(enabled: Boolean = true, onClick: () -> Unit): Modifier =
    clip(RoundedCornerShape(percent = 50))
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
        .padding(horizontal = 8.dp)

/** A small label: "测试", "重启验证", "我的方案". */
@Composable
private fun Chip(label: String, color: androidx.compose.ui.graphics.Color) {
    Text(
        text = label,
        fontSize = 9.sp,
        lineHeight = 11.sp,
        color = color,
        modifier = Modifier
            .background(color.copy(alpha = 0.16f), RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/**
 * One package of the plan as this model ranks it: its position here, what it is, and how many
 * likes the same package collected on phones of this exact model and ROM.
 */
@Composable
private fun PackageRankRow(
    pkg: String,
    rank: PackageRank?,
    app: AppInfo?,
    verdict: SafetyVerdict?,
    /** 本机没装这个包时，总库/社区上报里填的名字；空则退回包名。 */
    fallbackName: String = "",
    /** True when this phone no longer has the package: its package line is painted red. */
    removed: Boolean = false,
    onClick: () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    // Only the package line turns red, exactly as the uninstall ranking does it: the app's name is
    // how the row is read, while the package name is the thing that actually went.
    val goneColor = colors.error
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The position is the whole point of the section, so it leads the row.
        Box(
            modifier = Modifier
                // 三位数（方案包数能过 100）以前塞不进 26dp，会被裁掉：按位数给宽度。
                .widthIn(min = 26.dp)
                .height(26.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(
                    when (rank?.rank) {
                        1 -> colors.primary
                        2 -> colors.tertiary
                        3 -> colors.secondary
                        else -> colors.surfaceContainerHighest
                    }
                )
                .padding(horizontal = if ((rank?.rank ?: 0) >= 10) 4.dp else 0.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = rank?.let { "${it.rank}" } ?: "—",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = when (rank?.rank) {
                    1 -> colors.onPrimary
                    2 -> colors.onTertiary
                    3 -> colors.onSecondary
                    else -> colors.onSurfaceVariant
                },
            )
        }
        Spacer(Modifier.width(8.dp))
        if (app != null) AppIconImage(app, size = PACKAGE_ICON) else Spacer(Modifier.width(PACKAGE_ICON))
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = app?.name ?: fallbackName.ifBlank { pkg },
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = pkg,
                fontFamily = FontFamily.Monospace,
                fontSize = 9.sp,
                lineHeight = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (removed) goneColor else colors.onSurfaceVariant,
            )
        }
        // One number, one line, the wording the ranking page uses: how many people marked it.
        // How many plans it was marked in is a detail — the package's own page has room for it.
        // Only when it is ranked here: "Not ranked" beside a grey "未知" chip was two dim labels
        // stacked in the spot where the number belongs.
        rank?.let { marked ->
            Text(
                text = stringResource(Res.string.ranking_marks, marked.votes),
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                color = colors.onSurface,
            )
            Spacer(Modifier.width(6.dp))
        }
        SafetyChip(verdict)
        // The row opens the package's own page; a chevron says that without a word of copy.
        Spacer(Modifier.width(3.dp))
        FlGlyphIcon(glyph = FlGlyphs.chevronForward, size = 12.dp, tint = colors.outline)
    }
}

@Composable
private fun SafetyChip(verdict: SafetyVerdict?) {
    val (label, color) = when (verdict?.status) {
        SafetyStatus.CRITICAL -> stringResource(Res.string.plan_status_critical) to MaterialTheme.colorScheme.error
        SafetyStatus.RISKY -> stringResource(Res.string.plan_status_risky) to MaterialTheme.colorScheme.tertiary
        SafetyStatus.SAFE -> stringResource(Res.string.plan_status_safe) to MaterialTheme.colorScheme.primary
        null -> stringResource(Res.string.plan_status_unknown) to MaterialTheme.colorScheme.outline
    }
    Text(
        text = label,
        fontSize = 9.sp,
        lineHeight = 11.sp,
        color = color,
        modifier = Modifier
            .background(color.copy(alpha = 0.12f), RoundedCornerShape(4.dp))
            .padding(horizontal = 5.dp, vertical = 1.dp),
    )
}

/**
 * The comment section's one header: how many there are on the left, in the same voice as every
 * other section title, and the order switcher on the right. The switcher is dropped while there
 * are no comments — an ordering control over an empty list is a dead control.
 */
@Composable
private fun CommentSectionHeader(
    count: Int,
    order: CommentOrder,
    onOrderChange: (CommentOrder) -> Unit,
    showOrder: Boolean,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(Res.string.plan_comments_total, count),
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
            )
            Spacer(Modifier.weight(1f))
            if (showOrder) CommentOrderRow(order = order, onOrderChange = onOrderChange, inline = true)
        }
        HorizontalDivider(modifier = Modifier.padding(top = 6.dp))
    }
}

/** A section heading over its own one-line explanation. */
@Composable
private fun SectionTitle(title: String, subtitle: String?) {
    Column(modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 6.dp)) {
        Text(
            text = title,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
        )
        if (subtitle != null) {
            Text(
                text = subtitle,
                fontSize = 10.sp,
                lineHeight = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        HorizontalDivider(modifier = Modifier.padding(top = 6.dp))
    }
}

/**
 * What the foot of the page shows while the package filter is open: a slim entry to the comments.
 *
 * The composer is the bar the page normally ends with, but a filter and a comment box are two
 * different things to do on the same page and only one of them can own the foot — a keyboard popping
 * up under a field that was just opened to type a package name is the wrong half of the page
 * fighting for the caret. So the foot becomes this: the thread's own count, and one tap that closes
 * the filter and brings the composer back.
 */
@Composable
private fun CommentTabBar(count: Int, onOpen: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(modifier = Modifier.fillMaxWidth(), tonalElevation = 3.dp) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                // The bar clears the navigation bar itself: the composer does, and this stands in
                // for the composer.
                .padding(
                    bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
                )
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .clip(RoundedCornerShape(percent = 50))
                .background(colors.surfaceContainerHighest)
                .clickable(onClick = onOpen)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Outlined.ChatBubbleOutline,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = colors.onSurfaceVariant,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(
                if (count > 0) Res.string.plan_comments_tab else Res.string.plan_comments_tab_plain,
                count,
            ),
                fontSize = 13.sp,
                color = colors.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = Icons.Outlined.Edit,
                contentDescription = stringResource(Res.string.plan_write_comment),
                modifier = Modifier.size(16.dp),
                tint = colors.onSurfaceVariant,
            )
        }
    }
}
