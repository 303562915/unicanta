package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.samolego.canta.data.cache.ScreenCache
import kotlinx.serialization.Serializable
import io.github.samolego.canta.data.community.BannedUsers
import io.github.samolego.canta.data.community.CommunityPlan
import io.github.samolego.canta.data.community.DeletionRecord
import io.github.samolego.canta.data.community.DeletionRecordResult
import io.github.samolego.canta.data.community.PlansByOwnerResult
import io.github.samolego.canta.data.community.UserProfileResult
import io.github.samolego.canta.data.community.MyComment
import io.github.samolego.canta.data.community.PlanRepository
import io.github.samolego.canta.data.community.PlanSavedStore
import io.github.samolego.canta.data.community.SocialRepository
import io.github.samolego.canta.data.community.SocialUserProfile
import io.github.samolego.canta.data.community.SponsorDetailEntry
import io.github.samolego.canta.data.community.SponsorOwnerDetail
import io.github.samolego.canta.data.community.TitleStore
import io.github.samolego.canta.data.community.UserTitle
import io.github.samolego.canta.ui.component.TitleChip
import io.github.samolego.canta.ui.component.AuthorLabel
import io.github.samolego.canta.ui.component.AvatarLoader
import io.github.samolego.canta.ui.component.AvatarViewerDialog
import io.github.samolego.canta.ui.component.BannedNotice
import io.github.samolego.canta.ui.component.CantaDialog
import io.github.samolego.canta.ui.component.GlassDropdownMenu
import io.github.samolego.canta.ui.component.MyCommentRow
import io.github.samolego.canta.ui.component.PersonAvatar
import io.github.samolego.canta.ui.component.PickConversationDialog
import io.github.samolego.canta.ui.component.UnreadRed
import io.github.samolego.canta.ui.component.commentTargetLabel
import io.github.samolego.canta.ui.fl.FlGlyph
import io.github.samolego.canta.ui.fl.FlGlyphIcon
import io.github.samolego.canta.ui.fl.FlGlyphs
import io.github.samolego.canta.ui.fl.FlText
import kotlinx.coroutines.launch
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.app_version
import io.github.samolego.canta.generated.resources.banned_profile_title
import io.github.samolego.canta.generated.resources.dr_load_failed
import io.github.samolego.canta.generated.resources.up_action_failed
import io.github.samolego.canta.generated.resources.up_back
import io.github.samolego.canta.generated.resources.up_close
import io.github.samolego.canta.generated.resources.up_comments_backend
import io.github.samolego.canta.generated.resources.up_comments_failed
import io.github.samolego.canta.generated.resources.up_comments_loading
import io.github.samolego.canta.generated.resources.up_deletion_record
import io.github.samolego.canta.generated.resources.up_android_id
import io.github.samolego.canta.generated.resources.up_device
import io.github.samolego.canta.generated.resources.up_device_key
import io.github.samolego.canta.generated.resources.up_password_set
import io.github.samolego.canta.generated.resources.up_edit_profile
import io.github.samolego.canta.generated.resources.up_empty_bio
import io.github.samolego.canta.generated.resources.up_follow
import io.github.samolego.canta.generated.resources.up_following
import io.github.samolego.canta.generated.resources.up_go_sync
import io.github.samolego.canta.generated.resources.up_ip
import io.github.samolego.canta.generated.resources.up_load_more_comments
import io.github.samolego.canta.generated.resources.up_loading_more
import io.github.samolego.canta.generated.resources.up_loading_short
import io.github.samolego.canta.generated.resources.up_more
import io.github.samolego.canta.generated.resources.up_channel_beta
import io.github.samolego.canta.generated.resources.up_last_seen
import io.github.samolego.canta.generated.resources.up_need_identity
import io.github.samolego.canta.generated.resources.up_no_comments
import io.github.samolego.canta.generated.resources.up_no_comments_other
import io.github.samolego.canta.generated.resources.up_no_page
import io.github.samolego.canta.generated.resources.up_no_plans
import io.github.samolego.canta.generated.resources.up_no_saved
import io.github.samolego.canta.generated.resources.up_offline
import io.github.samolego.canta.generated.resources.up_processing
import io.github.samolego.canta.generated.resources.up_record_local
import io.github.samolego.canta.generated.resources.up_record_synced
import io.github.samolego.canta.generated.resources.refresh
import io.github.samolego.canta.generated.resources.up_saved_failed
import io.github.samolego.canta.generated.resources.up_saved_loading
import io.github.samolego.canta.generated.resources.up_search
import io.github.samolego.canta.generated.resources.up_search_soon
import io.github.samolego.canta.generated.resources.up_see_all
import io.github.samolego.canta.generated.resources.up_sent
import io.github.samolego.canta.generated.resources.up_share_card
import io.github.samolego.canta.generated.resources.up_social_incomplete
import io.github.samolego.canta.generated.resources.up_sponsor_empty
import io.github.samolego.canta.generated.resources.up_sponsor_failed
import io.github.samolego.canta.generated.resources.up_sponsor_other
import io.github.samolego.canta.generated.resources.up_sponsor_token
import io.github.samolego.canta.generated.resources.up_sponsor_total
import io.github.samolego.canta.generated.resources.up_sponsor_unavailable
import io.github.samolego.canta.generated.resources.up_sponsors
import io.github.samolego.canta.generated.resources.up_stat_followers
import io.github.samolego.canta.generated.resources.up_stat_following
import io.github.samolego.canta.generated.resources.up_stat_uninstalled
import io.github.samolego.canta.generated.resources.up_stat_votes
import io.github.samolego.canta.generated.resources.up_tab_comments
import io.github.samolego.canta.generated.resources.up_tab_comments_plain
import io.github.samolego.canta.generated.resources.up_tab_saved
import io.github.samolego.canta.generated.resources.up_tab_saved_plain
import io.github.samolego.canta.generated.resources.up_tab_works
import io.github.samolego.canta.generated.resources.up_tab_works_plain
import io.github.samolego.canta.generated.resources.up_unknown
import io.github.samolego.canta.generated.resources.up_unknown_user
import io.github.samolego.canta.generated.resources.up_view
import io.github.samolego.canta.generated.resources.up_view_titles
import io.github.samolego.canta.generated.resources.up_works_failed
import io.github.samolego.canta.generated.resources.update_channel_dev
import io.github.samolego.canta.generated.resources.update_channel_stable
import io.github.samolego.canta.util.BeijingTime
import io.github.samolego.canta.util.currentTimeMillis
import kotlinx.datetime.toLocalDateTime
import kotlin.time.ExperimentalTime
import org.jetbrains.compose.resources.stringResource

/** 封面高度：抖音那一张背景图的份量，白字压在它下半截。 */
private val CoverHeight = 190.dp

/** 封面右上角机型照片的高度：以高度为基准，宽度按图片自身比例自适应。 */
private val DevicePhotoHeight = 130.dp

/** 头像直径，以及那圈白色描边的宽度。 */
private val AvatarSize = 96.dp
private val AvatarRing = 3.dp

/** 头像往下压出封面的那一截；[CoverGap] 是封面之后留给这半截头像的高度。 */
private val AvatarHang = 36.dp
private val CoverGap = AvatarHang + 8.dp

/** 封面上那几个半透明圆钮的直径。 */
private val GlassButtonSize = 32.dp

/** 关注按钮的高度、私信方钮的宽度，以及两个按钮共用的圆角。 */
private val FollowHeight = 44.dp
private val MessageButtonWidth = 56.dp
private val ActionShape = RoundedCornerShape(10.dp)

/** 「作品 / 收藏」页签下面那条选中下划线。 */
private val TabUnderlineWidth = 28.dp

/** 作品与收藏两栏的格子缝：一条一行，卡片之间留两个点的缝。 */
private val GridGap = 2.dp

/** 「最近评论」一次拉几条：一屏放得下十来条，够看也够点「加载更多」。 */
private const val ProfileCommentsPage = 20

/** 主页下面的三栏页签：作品、收藏、最近评论。 */
private enum class ProfileTab { Plans, Favorites, Comments }

/**
 * 这一页的一屏快照。
 *
 * 为什么放在 [ScreenCache] 而不是这里的 `remember`：这一页每次被导航进来都是新的 Composable
 * 实例，`remember` 跟着一起没了，于是「进主页 → 骨架 → 转圈 → 等网络」成了固定动作。存一份只读
 * 快照在进程里，进来先把上一次画的东西摆上，网络回来了那一版再顶上去。
 *
 * 只放画一屏需要的只读数据（[SocialUserProfile] / [CommunityPlan] 都是不可变 data class）；
 * 不存 MutableState、不存协程、不存回调——那些属于这一份 Composable 实例，存下来要么泄漏，
 * 要么一读就是错的状态。
 *
 * [following] 单独存一份：它虽然等于 `profile.iFollow`，但点过关注之后本地那个值会先变，
 * 下次进来不带它的话先画出来的会是「还没关注」，看着像点丢了。
 */
@Serializable
private data class UserProfileSnapshot(
    val profile: SocialUserProfile?,
    val plans: List<CommunityPlan>? = null,
    val following: Boolean,
    val profileLoaded: Boolean = profile != null,
    val plansLoaded: Boolean = plans != null,
)

/**
 * 缓存键带上 [owner]：不同人的主页不能共用一格，否则点开 B 会先闪一下 A 的封面、数字和作品。
 *
 * 身份为空时返回 null（这个页面不读也不写缓存）：第一帧的身份可能是异步拿到之前的空串，
 * 空身份那一格会被所有人串用。
 */
private const val ProfileCachePrefix = "screen:profile:"

internal fun profileCacheKey(owner: String, viewer: String = ""): String? =
    owner.trim().takeIf { it.isNotEmpty() }?.let { "$ProfileCachePrefix$it:$viewer" }

internal fun profileCachePrefix(owner: String): String? =
    owner.trim().takeIf { it.isNotEmpty() }?.let { "$ProfileCachePrefix$it:" }

/**
 * 一个人的主页，照抖音个人主页的样子排：一张封面横幅、压着封面的圆头像与昵称、一行
 * 「获赞 / 关注 / 粉丝」、简介与 IP、关注 + 私信两个按钮、两栏页签，最后是作品网格。
 *
 * 这一页只画后端真的存了的东西：数字来自 [SocialRepository.userProfile]，作品来自
 * [PlanRepository.plansByOwner]；成功返回空列表才显示 0，失败或尚未返回时保留旧数据并明确显示
 * 未知/重试状态，不把网络故障伪装成空页面。简介来自
 * [SocialUserProfile.bio]，本人看这一页时右侧有一支笔，点开改（[SocialRepository.setBio]）；
 * 没写过就还是那一句「这个人很懒」占位。
 *
 * @param owner 主页是谁的：身份字符串，也是昵称拿不到时的兜底名字。
 * @param viewer 看这一页的人，关注按钮写的就是他和 [owner] 之间那条边。
 * @param onOpenPlan 点作品格子，打开那个方案。
 * @param onOpenChat 点私信，把 [owner] 交给调用方去开会话。
 */
@Composable
fun UserProfileScreen(
    repository: PlanRepository,
    social: SocialRepository,
    owner: String,
    viewer: String,
    onOpenPlan: (planId: Long) -> Unit,
    onOpenChat: (owner: String) -> Unit,
    onNavigateBack: () -> Unit,
    /** 点「关注」或「粉丝」那一格：打开那一栏的名单，[followers] 为 true 时是粉丝。 */
    onOpenFollows: (followers: Boolean) -> Unit = {},
    onMessage: (String) -> Unit = {},
    /**
     * 收起来的方案（见 [PlanSavedStore]）：主页这一栏的星读它、写它。
     *
     * 收藏只在本机；null 时这里不画星、"收藏"那一栏也就只有一句空态。
     */
    savedPlans: PlanSavedStore? = null,
    /**
     * 看的是**自己**的主页时，那颗「编辑资料」按哪去（见 [ProfileActionRow] 的 `isSelf`）。
     *
     * 「我的」页那张身份卡现在点正文就到这一页，所以这条路径是常态而不是边角：自己看自己时
     * 「+ 关注」「私聊」都没有意义（关注自己写不进去，私聊自己是跟自己开会话），整行换成一颗
     * 「编辑资料」，落到改名换头像那一页。
     */
    onEditProfile: () -> Unit = {},
    /** 点「卸载记录」入口：打开 TA 同步到云端的那份名单（独立页面）。 */
    onOpenDeletion: (owner: String) -> Unit = {},
    /** 点主页上那一行称号：打开称号页看 TA 的全部称号与进度。 */
    onOpenTitles: (owner: String) -> Unit = {},
    /**
     * 称号与赞助明细的数据层。主页那行称号本身来自 `user_profile`（不依赖它）；
     * 只有点「赞助者」查明细时用它，null 时那一枚点了没有反应。
     */
    titleStore: TitleStore? = null,
    /**
     * 点「最近评论」里的一条方案评论：打开那份方案，并停在这条评论上。
     *
     * 带评论号是为了让详情页把这一条排到最前、展开它的回复——从主页点一条，看到的就是他写的那
     * 一行，而不是方案页的列表头。
     */
    onOpenPlanComment: (planId: Long, commentId: Long) -> Unit = { _, _ -> },
    /** 点「最近评论」里的一条应用评论：打开那个应用页，并停在这条评论上。 */
    onOpenAppComment: (packageName: String, commentId: Long) -> Unit = { _, _ -> },
    /** 点「最近评论」里的一条机场评论：打开那条机场，并停在这条评论上。 */
    onOpenAirportComment: (airportId: Long, commentId: Long) -> Unit = { _, _ -> },
    /** 点「最近评论」里的一条推荐评论：打开那个推荐条目，并停在这条评论上。 */
    onOpenRecommendComment: (suggestionId: Long, commentId: Long) -> Unit = { _, _ -> },
) {
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    // 这个人的账号被封了没有：头像上的章由 `PersonAvatar` 自己判，这里只管页头那条说明。
    val bannedIds by BannedUsers.flow.collectAsState()
    val ownerBanned = owner.isNotBlank() && owner.trim() in bannedIds

    // 上一屏留在进程里的快照：有它就直接铺上，`loading` 从 false 开始，不再闪骨架。
    val cacheKey = profileCacheKey(owner, viewer)
    val cached = remember(owner, viewer) { cacheKey?.let { key -> ScreenCache.get<UserProfileSnapshot>(key) } }
    val cachedProfileLoaded = cached?.profileLoaded == true || cached?.profile != null
    val cachedPlansLoaded = cached?.plansLoaded == true || cached?.plans != null
    var loading by remember(owner, viewer) { mutableStateOf(!cachedProfileLoaded) }
    var plansLoading by remember(owner, viewer) { mutableStateOf(!cachedPlansLoaded) }
    var profile by remember(owner, viewer) { mutableStateOf(cached?.profile) }
    var profileLoaded by remember(owner, viewer) { mutableStateOf(cachedProfileLoaded) }
    var plans by remember(owner, viewer) { mutableStateOf(cached?.plans.orEmpty()) }
    var following by remember(owner, viewer) { mutableStateOf(cached?.following ?: false) }
    var plansLoaded by remember(owner, viewer) { mutableStateOf(cachedPlansLoaded) }
    /** 同步到云端的卸载记录；null = 没同步、或这份不可见（本人能看自己的私密，别人只看公开）。 */
    var deletion by remember(owner, viewer) { mutableStateOf<DeletionRecord?>(null) }
    var deletionLoaded by remember(owner, viewer) { mutableStateOf(false) }
    /** 卸载记录这一次没读成：此时不能把它当成「没有同步」，也不能显示成 0 个。 */
    var deletionFailed by remember(owner, viewer) { mutableStateOf(false) }
    var busy by remember(owner, viewer) { mutableStateOf(false) }
    // 名片分享：点开时弹会话选择，选完由对话框自己调接口。
    var sharing by remember(owner, viewer) { mutableStateOf(false) }
    var tab by remember(owner, viewer) { mutableStateOf(ProfileTab.Plans) }
    var profileProblem by remember(owner, viewer) { mutableStateOf<String?>(null) }
    var worksProblem by remember(owner, viewer) { mutableStateOf<String?>(null) }
    var reloads by remember(owner, viewer) { mutableIntStateOf(0) }
    // 「赞助者」称号点开后的明细：一次请求，失败只留一句话（不弹第二个框）。
    var sponsorDetail by remember(owner, viewer) { mutableStateOf<SponsorOwnerDetail?>(null) }
    var sponsorProblem by remember(owner, viewer) { mutableStateOf<String?>(null) }
    var sponsorLoading by remember(owner, viewer) { mutableStateOf(false) }
    fun persistSnapshot() {
        cacheKey?.let { key ->
            ScreenCache.put(
                key,
                UserProfileSnapshot(
                    profile = profile,
                    plans = plans.takeIf { plansLoaded },
                    following = following,
                    profileLoaded = profileLoaded,
                    plansLoaded = plansLoaded,
                ),
            )
        }
    }
    // 下面这些提示在点击回调 / 协程里赋值，那里读不了 stringResource，先在这里取好。
    val txtSponsorUnavailable = stringResource(Res.string.up_sponsor_unavailable)
    val txtCommentsFailed = stringResource(Res.string.up_comments_failed)
    val txtCommentsBackendFmt = stringResource(Res.string.up_comments_backend)
    val txtSponsorFailed = stringResource(Res.string.up_sponsor_failed)
    val txtNoPage = stringResource(Res.string.up_no_page)
    val txtSocialIncomplete = stringResource(Res.string.up_social_incomplete)
    val txtWorksFailed = stringResource(Res.string.up_works_failed)
    val txtOffline = stringResource(Res.string.up_offline)
    val txtSearchSoon = stringResource(Res.string.up_search_soon)
    val txtNeedIdentity = stringResource(Res.string.up_need_identity)
    val txtActionFailed = stringResource(Res.string.up_action_failed)
    val openSponsor: (String) -> Unit = { who ->
        if (titleStore == null) {
            sponsorProblem = txtSponsorUnavailable
        } else {
            scope.launch {
                sponsorLoading = true
                sponsorProblem = null
                val fresh = titleStore.sponsorByOwner(who)
                if (fresh == null) {
                    sponsorProblem = txtSponsorFailed
                } else {
                    sponsorDetail = fresh
                }
                sponsorLoading = false
            }
        }
    }
    // 收藏只写本机（[PlanSavedStore]），所以这一页自己留一份编号与一个版本号：点了星当场重画。
    var savedPlanIds by remember(owner) { mutableStateOf(savedPlans?.savedIds().orEmpty()) }
    var savesVersion by remember(owner) { mutableIntStateOf(0) }
    // 「收藏」那一栏要画出方案本身，而这台机器上只存了编号：编号逐条去问后端，问不到的跳过。
    var savedPlanRows by remember(owner) { mutableStateOf<List<CommunityPlan>>(emptyList()) }
    var savedLoading by remember(owner) { mutableStateOf(false) }
    val toggleSaved: (CommunityPlan) -> Unit = { plan ->
        savedPlans?.let { store ->
            store.toggleSaved(plan.id)
            savedPlanIds = store.savedIds()
            savesVersion++
        }
    }

    // 「最近评论」这一栏：这个身份写过的评论，按时间倒序一页 20 条。
    // 第一次切到这一栏才问，问过就留着——出去看了个方案再回来，不该重新转一次圈。
    var comments by remember(owner, viewer) { mutableStateOf<List<MyComment>>(emptyList()) }
    var commentsLoaded by remember(owner, viewer) { mutableStateOf(false) }
    var commentsLoading by remember(owner, viewer) { mutableStateOf(false) }
    var commentsMore by remember(owner, viewer) { mutableStateOf(false) }
    var commentsBusyMore by remember(owner, viewer) { mutableStateOf(false) }
    var commentsProblem by remember(owner, viewer) { mutableStateOf<String?>(null) }

    LaunchedEffect(savedPlanIds, savesVersion, tab) {
        if (tab != ProfileTab.Favorites) return@LaunchedEffect
        val wanted = savedPlanIds
        if (wanted.isEmpty()) {
            savedPlanRows = emptyList()
            return@LaunchedEffect
        }
        savedLoading = savedPlanRows.isEmpty()
        val rows = wanted.take(20).mapNotNull { id -> repository.planById(id) }
        if (rows.isNotEmpty()) savedPlanRows = rows
        savedLoading = false
    }

    // 「最近评论」的第一页：**只传 owner，不带 token**。token 是本机身份的证明，拿它去读别人的
    // 评论只会让后端把两个身份塞进同一条 where，读出来的是两个人的评论混在一起。
    LaunchedEffect(tab, owner, viewer) {
        // 只在这一栏、还没读过、而且知道主页是谁的时候问。条件里不看 `commentsLoading`：
        // 那个标志只管画，拿它当门会让一次被取消的读取把这一栏永久锁死。
        if (tab != ProfileTab.Comments || commentsLoaded || owner.isEmpty()) {
            return@LaunchedEffect
        }
        commentsLoading = true
        commentsProblem = null
        try {
            val page = repository.myCommentsPage(
                owner = owner,
                token = "",
                offset = 0,
                limit = ProfileCommentsPage,
            )
            val problem = profileCommentsProblem(repository, txtCommentsFailed, txtCommentsBackendFmt)
            // 失败不把这一栏标成「已经读过了」：否则这一页永远停在加载失败，再切回来也不会重问。
            if (problem == null) {
                comments = page.items
                commentsMore = page.hasMore
                commentsLoaded = true
            } else {
                commentsProblem = problem
            }
        } finally {
            commentsLoading = false
        }
    }

    /** 滚到底时点「加载更多」：再要一页，按 id 去重后接在后面。 */
    val loadMoreComments: () -> Unit = {
        if (commentsMore && !commentsBusyMore) {
            scope.launch {
                commentsBusyMore = true
                try {
                    val next = repository.myCommentsPage(
                        owner = owner,
                        token = "",
                        offset = comments.size,
                        limit = ProfileCommentsPage,
                    )
                    val problem = profileCommentsProblem(repository, txtCommentsFailed, txtCommentsBackendFmt)
                    if (problem == null) {
                        comments = (comments + next.items).distinctBy { it.id }
                        commentsMore = next.hasMore
                        commentsProblem = null
                    } else {
                        commentsProblem = problem
                    }
                } finally {
                    commentsBusyMore = false
                }
            }
        }
    }

    /**
     * 点一条评论：落到它所在的那一页、那一条评论上。
     *
     * 四种落点都要接：以前只接了方案和应用，机场与推荐那两种点了没反应（前台提示"暂时不能跳"），
     * 而这两类评论恰恰是最容易找不到的。落点由后端给的 `ref` 决定（见 `MyComment.ref`）。
     */
    val openComment: (MyComment) -> Unit = { comment ->
        val plan = comment.planIdOrNull()
        val pkg = comment.packageOrNull()
        val airport = comment.airportIdOrNull()
        val recommend = comment.recommendIdOrNull()
        when {
            pkg != null -> onOpenAppComment(pkg, comment.id)
            plan != null -> onOpenPlanComment(plan, comment.id)
            airport != null -> onOpenAirportComment(airport, comment.id)
            recommend != null -> onOpenRecommendComment(recommend, comment.id)
            // 后端还没给出落点（老后端没有 ref 列，或者推荐的地址已经不在目录里）：说清楚，不装死。
            else -> onMessage(txtNoPage)
        }
    }

    LaunchedEffect(owner, viewer, reloads) {
        profileProblem = null
        loading = !profileLoaded
        try {
            when (val result = social.userProfileResult(owner, viewer)) {
                is UserProfileResult.Success -> {
                    val fresh = result.profile
                    if (fresh == null) {
                        profileProblem = txtSocialIncomplete.replace("%1\$s", "empty_profile")
                    } else {
                        profile = fresh
                        profileLoaded = true
                        following = fresh.iFollow
                        profileProblem = null
                        persistSnapshot()
                    }
                }
                is UserProfileResult.Failed -> {
                    profileProblem = txtSocialIncomplete.replace("%1\$s", result.reason)
                }
                UserProfileResult.NetworkFailure -> {
                    profileProblem = txtOffline
                }
            }
        } finally {
            loading = false
        }
    }

    LaunchedEffect(owner, viewer, reloads) {
        worksProblem = null
        plansLoading = !plansLoaded
        try {
            when (val result = repository.plansByOwnerResult(owner)) {
                is PlansByOwnerResult.Success -> {
                    plans = result.plans
                    plansLoaded = true
                    worksProblem = null
                    persistSnapshot()
                }
                is PlansByOwnerResult.Failed -> {
                    worksProblem = txtWorksFailed.replace("%1\$s", result.reason)
                }
                PlansByOwnerResult.NetworkFailure -> {
                    worksProblem = txtOffline
                }
            }
        } finally {
            plansLoading = false
        }
    }

    // 同步到云端的卸载记录：`deletionGetResult` 内部带本机凭据，本人读得到自己的私密，别人只读到公开。
    // 键上也要带 [viewer]：身份是异步读进来的，刚进页那一帧 viewer 还是空串，之后才变成号码。
    // 若只键 owner，身份一到 `remember(owner, viewer)` 就把 deletion 重置回 null，而这次 effect
    // 不会重跑，主页就永远停在「未同步」。带上 viewer，身份一到就重读一次。
    LaunchedEffect(owner, viewer, reloads) {
        deletionLoaded = false
        deletionFailed = false
        when (val result = repository.deletionGetResult(owner)) {
            is DeletionRecordResult.Found -> {
                deletion = result.record
                deletionLoaded = true
            }
            DeletionRecordResult.Empty -> {
                deletion = null
                deletionLoaded = true
            }
            // 失败与「没有同步记录」分开：不保留上一次的记录，也不显示成 0。
            DeletionRecordResult.NetworkFailure,
            DeletionRecordResult.InvalidResponse,
            is DeletionRecordResult.Failed -> {
                deletion = null
                deletionFailed = true
            }
        }
    }

    val shown = profile
    // 这台手机的机型照片：按零售编号查 device_images.json（图床 → Pages → raw），再下图床那张。
    // 纯装饰：查不到 / 下不下来就是 null，设备那一行照旧只写字，不闪骨架也不报错。
    val deviceModel = shown?.model.orEmpty()
    var devicePhoto by remember(owner, deviceModel) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(deviceModel) {
        devicePhoto = if (deviceModel.isNotBlank()) {
            repository.deviceImage(deviceModel)?.image?.takeIf { it.isNotBlank() }
                ?.let { AvatarLoader.load(it) }
        } else null
    }
    val displayName = (shown?.name ?: "").ifBlank { owner }.ifBlank { stringResource(Res.string.up_unknown_user) }
    val planCount = when {
        plansLoaded -> plans.size
        profileLoaded && shown != null -> shown.plans
        else -> null
    }

    Box(modifier = Modifier.fillMaxSize().background(scheme.surfaceContainerLowest)) {
        LazyVerticalGrid(
            // 作品与收藏都是**方案卡**，一条一行：和「安全规则」页那份方案列表同一张卡
            // （`PlanCard`），所以同一条方案在三个地方读起来是同一个东西。
            columns = GridCells.Fixed(1),
            modifier = Modifier.fillMaxSize(),
            // 水平留白不写在 contentPadding 上：那样封面、头像、页签会跟着一起缩进，整页左右
            // 各空出一条带子。这一页的头（封面/头像/统计/页签）必须贴边，卡片才缩进——
            // 所以左右那 12dp 由下面每张 `PlanCard` 自己的 modifier 给。
            contentPadding = PaddingValues(bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(GridGap),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
                // 封面、数字、简介、按钮、页签全是这一格：它们横跨三列，跟着同一只手一起滚。
                item(key = "profile-head", span = { GridItemSpan(maxLineSpan) }) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(scheme.surfaceContainerLowest),
                    ) {
                        ProfileCover(
                            name = displayName,
                            owner = owner,
                            onBack = onNavigateBack,
                            onSearch = { onMessage(txtSearchSoon) },
                            onRetry = { reloads++ },
                            onShare = if (viewer.isNotBlank()) {
                                { sharing = true }
                            } else {
                                null
                            },
                            lastSeenAt = shown?.lastSeenAt.orEmpty(),
                            devicePhoto = devicePhoto,
                        )
                        Spacer(Modifier.height(CoverGap))
                        ProfileStats(
                            votes = if (profileLoaded) shown?.votes ?: 0 else null,
                            following = if (profileLoaded) shown?.following ?: 0 else null,
                            followers = if (profileLoaded) shown?.followers ?: 0 else null,
                            // 同步到云端那份名单里的卸载数：别人看到的是他同步上来的，不代表最终。
                            // 这一次没读成时给 null，显示成「—」而不是谎报 0。
                            uninstalled = when {
                                deletionFailed || !deletionLoaded -> null
                                deletion == null -> 0
                                else -> deletion?.uninstall?.size ?: 0
                            },
                            onOpenFollowing = { onOpenFollows(false) },
                            onOpenFollowers = { onOpenFollows(true) },
                            onOpenUninstalled = { onOpenDeletion(owner) },
                        )
                        Spacer(Modifier.height(10.dp))
                        ProfileTitlesRow(
                            titles = shown?.titles.orEmpty(),
                            owner = owner,
                            onOpenTitles = onOpenTitles,
                            onOpenSponsor = { openSponsor(owner) },
                        )
                        ProfileBio(
                            bio = shown?.bio.orEmpty(),
                            deviceLabel = shown?.deviceLabel?.takeIf { it.isNotBlank() }
                                // 老数据没有设备字段时，用他最近上传的方案里的机型兜底。
                                ?: plans.firstNotNullOfOrNull { plan ->
                                    plan.deviceLabel.takeIf { it.isNotBlank() }
                                }.orEmpty(),
                            problem = profileProblem,
                            // 用 [shown] 而不是 [profile]：属地跟着它一起走就好。
                            ipRegion = shown?.ipRegion.orEmpty(),
                            // 他那台手机的 ANDROID_ID：两台机共用一个身份时，对着这一行就能看出来。
                            androidId = shown?.androidId.orEmpty(),
                            deviceKeyShort = shown?.deviceKeyShort.orEmpty(),
                            hasPassword = shown?.hasPassword == true,
                            appVersion = shown?.appVersion.orEmpty(),
                            appChannel = shown?.appChannel.orEmpty(),
                            appBuild = shown?.appBuild.orEmpty(),
                        )
                        Spacer(Modifier.height(2.dp))
                        ProfileActionRow(
                            following = following,
                            busy = busy,
                            // 自己看自己：不画「+ 关注」和「私聊」（写了也没用），换成一颗「编辑资料」。
                            isSelf = viewer.isNotEmpty() && viewer == owner,
                            onEditProfile = onEditProfile,
                            onToggleFollow = {
                                when {
                                    busy -> Unit
                                    viewer.isBlank() -> onMessage(txtNeedIdentity)
                                    else -> {
                                        val want = !following
                                        scope.launch {
                                            busy = true
                                            val next = social.setFollow(viewer, owner, want)
                                            // false 既可能是「写失败」也可能是「本来就没关注」，
                                            // 所以除了返回值还要看那两位错误标志。
                                            val refused = social.lastError != null ||
                                                social.lastFailureWasNetwork ||
                                                next != want
                                            busy = false
                                            if (refused) {
                                                onMessage(txtActionFailed)
                                            } else {
                                                following = next
                                                // 快照跟上：否则下次进来先画的是点关注之前那一版，
                                                // 按钮写着「+ 关注」而人明明刚点过。
                                                cacheKey?.let { key ->
                                                    ScreenCache.put(
                                                        key,
                                                        UserProfileSnapshot(
                                                            profile = profile,
                                                            plans = plans.takeIf { plansLoaded },
                                                            following = next,
                                                            profileLoaded = profileLoaded,
                                                            plansLoaded = plansLoaded,
                                                        ),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            },
                            onOpenChat = { onOpenChat(owner) },
                            // 自己都还没有身份，就没有"谁在分享"这件事，按钮不出现。
                            onShare = if (viewer.isNotBlank()) {
                                { sharing = true }
                            } else {
                                null
                            },
                        )
                        // 封了的人：头像已经在盖戳，页头再写一句为什么他的方案与评论都看不见。
                        if (ownerBanned) {
                            BannedNotice(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                title = stringResource(Res.string.banned_profile_title),
                            )
                        }
                        ProfileTabs(
                            planCount = planCount,
                            savedCount = savedPlanIds.size,
                            // 评论数要等那一栏真读过一次才知道：没读过就不写数字，别先摆一个 0。
                            commentCount = if (commentsLoaded) comments.size else null,
                            selected = tab,
                            onSelect = { tab = it },
                        )
                        // 名片分享的会话选择：Dialog 不占布局，放在这一列里也不会把下面顶开。
                        if (sharing) {
                            PickConversationDialog(
                                repository = social,
                                owner = viewer,
                                title = stringResource(Res.string.up_share_card),
                                preview = profile?.name?.ifBlank { "#$owner" } ?: "#$owner",
                                doneHint = stringResource(Res.string.up_sent),
                                onPick = { conversation ->
                                    social.sendCard(viewer, conversation.id, owner) != null
                                },
                                onDismiss = { sharing = false },
                            )
                        }
                        Spacer(Modifier.height(2.dp))
                    }
                }

                // 同步到云端的卸载记录：自己总能看到入口（没同步就显示"未同步"），别人只看公开的。
                if (deletion != null || (viewer.isNotEmpty() && viewer == owner)) {
                    item(key = "deletion-record", span = { GridItemSpan(maxLineSpan) }) {
                        val record = deletion
                        val recordFailed = deletionFailed
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(scheme.surface)
                                .clickable { onOpenDeletion(owner) }
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(Res.string.up_deletion_record),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = scheme.onSurface,
                                )
                                Text(
                                    text = when {
                                        record != null -> stringResource(Res.string.up_record_synced, record.counts)
                                        recordFailed -> stringResource(Res.string.dr_load_failed)
                                        !deletionLoaded -> stringResource(Res.string.up_loading_short)
                                        else -> stringResource(Res.string.up_record_local)
                                    },
                                    fontSize = 11.sp,
                                    color = scheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                            Text(
                                text = if (!deletionLoaded && !recordFailed) {
                                    stringResource(Res.string.up_loading_short)
                                } else if (record != null || recordFailed) {
                                    stringResource(Res.string.up_view)
                                } else {
                                    stringResource(Res.string.up_go_sync)
                                },
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = scheme.primary,
                            )
                        }
                    }
                }

                when (tab) {
                    ProfileTab.Plans -> {
                        if (plans.isEmpty()) {
                            item(key = "empty-plans", span = { GridItemSpan(maxLineSpan) }) {
                                ProfileEmptyNote(
                                    text = when {
                                        plansLoading -> stringResource(Res.string.up_loading_short)
                                        worksProblem != null -> worksProblem!!
                                        else -> stringResource(Res.string.up_no_plans)
                                    },
                                    onRetry = if (worksProblem != null) { { reloads++ } } else null,
                                )
                            }
                        } else {
                            if (worksProblem != null) {
                                item(key = "works-problem", span = { GridItemSpan(maxLineSpan) }) {
                                    ProfileEmptyNote(
                                        text = worksProblem!!,
                                        onRetry = { reloads++ },
                                    )
                                }
                            }
                            items(
                                items = plans,
                                key = { plan -> "plan-${plan.id}" },
                                span = { GridItemSpan(maxLineSpan) },
                            ) { plan ->
                                PlanCard(
                                    plan = plan,
                                    // 别人的主页：删不了、也不用在这里投票——票属于那份方案自己的页面。
                                    mine = false,
                                    foreign = false,
                                    saved = plan.id in savedPlanIds,
                                    // 左右那 12dp 只在卡片这一层：头（封面、头像、页签）贴边。
                                    modifier = Modifier.padding(horizontal = 12.dp),
                                    onOpen = { onOpenPlan(plan.id) },
                                    onToggleSave = { toggleSaved(plan) },
                                )
                            }
                        }
                    }
                    // 收藏只在本机：编号拿得到、方案本身要从后端逐条问回（见上面那个 effect）。
                    // 问不回来的那几条不画——收藏一个已经删掉的方案，画出来也点不开。
                    ProfileTab.Favorites -> {
                        val rows = savedPlanRows.filter { it.id in savedPlanIds }
                        when {
                            savedPlanIds.isEmpty() -> item(
                                key = "empty-favorites",
                                span = { GridItemSpan(maxLineSpan) },
                            ) {
                                ProfileEmptyNote(text = stringResource(Res.string.up_no_saved))
                            }
                            rows.isEmpty() -> item(
                                key = "loading-favorites",
                                span = { GridItemSpan(maxLineSpan) },
                            ) {
                                ProfileEmptyNote(
                                    text = if (savedLoading) stringResource(Res.string.up_saved_loading) else stringResource(Res.string.up_saved_failed),
                                )
                            }
                            else -> items(
                                items = rows,
                                key = { plan -> "saved-${plan.id}" },
                                span = { GridItemSpan(maxLineSpan) },
                            ) { plan ->
                                PlanCard(
                                    plan = plan,
                                    mine = false,
                                    foreign = false,
                                    saved = true,
                                    modifier = Modifier.padding(horizontal = 12.dp),
                                    onOpen = { onOpenPlan(plan.id) },
                                    onToggleSave = { toggleSaved(plan) },
                                )
                            }
                        }
                    }
                    // 「最近评论」：这个人写过的评论，一条一行，点一行就落到那条评论上。
                    //
                    // 这一栏不给删、也不给赞：别人的评论不归这台机器管，红桶和「已赞」都是别人的事。
                    // 读的顺序和「我的评论」一样（`comments_by_author`，按时间倒序分页）。
                    ProfileTab.Comments -> {
                        val rows = comments
                        val reason = commentsProblem
                        when {
                            // 读挂了：原因摆出来，别让人对着一片空白猜。
                            rows.isEmpty() && reason != null -> item(
                                key = "comments-problem",
                                span = { GridItemSpan(maxLineSpan) },
                            ) {
                                ProfileEmptyNote(text = reason)
                            }
                            rows.isEmpty() && (commentsLoading || !commentsLoaded) -> item(
                                key = "comments-loading",
                                span = { GridItemSpan(maxLineSpan) },
                            ) {
                                ProfileEmptyNote(text = stringResource(Res.string.up_comments_loading))
                            }
                            rows.isEmpty() -> item(
                                key = "comments-empty",
                                span = { GridItemSpan(maxLineSpan) },
                            ) {
                                ProfileEmptyNote(
                                    text = if (viewer.isNotEmpty() && viewer == owner) {
                                        stringResource(Res.string.up_no_comments)
                                    } else {
                                        stringResource(Res.string.up_no_comments_other)
                                    },
                                )
                            }
                            else -> {
                                // 有内容、但「加载更多」那一下挂了：原因摆在列表顶上，已读的照旧留着。
                                if (reason != null) {
                                    item(key = "comments-problem", span = { GridItemSpan(maxLineSpan) }) {
                                        ProfileEmptyNote(text = reason)
                                    }
                                }
                                items(
                                    items = rows,
                                    key = { comment -> "comment-${comment.id}" },
                                    span = { GridItemSpan(maxLineSpan) },
                                ) { comment ->
                                    MyCommentRow(
                                        // 头像与首字用主页这个人的：这一栏全是他的评论。
                                        author = displayName,
                                        owner = owner,
                                        body = comment.body,
                                        targetLabel = commentTargetLabel(comment),
                                        createdAt = comment.createdAt,
                                        replies = comment.replies,
                                        likes = comment.likes,
                                        // 一整栏都是同一个人：每行再画一遍头像只是噪音。
                                        showAvatar = false,
                                        // 和方案卡同一层外边距，卡片之间留一条缝。
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                        onOpen = { openComment(comment) },
                                        // 别人的评论没有删除权：这一行的红桶不出现。
                                        onDelete = null,
                                    )
                                }
                                if (commentsMore) {
                                    item(key = "comments-more", span = { GridItemSpan(maxLineSpan) }) {
                                        ProfileMoreNote(
                                            text = if (commentsBusyMore) stringResource(Res.string.up_loading_more) else stringResource(Res.string.up_load_more_comments),
                                            onClick = loadMoreComments,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

    // 赞助明细：点「赞助者」那枚称号，看金额 / token、时间与当时写的那句话。
    // 与简介对话框用同一个 CantaDialog；内容超出 340dp 就在框里滚，不把整页顶高。
    if (sponsorLoading || sponsorDetail != null || sponsorProblem != null) {
        CantaDialog(
            onDismissRequest = {
                if (!sponsorLoading) {
                    sponsorDetail = null
                    sponsorProblem = null
                }
            },
            title = stringResource(Res.string.up_sponsors),
            buttons = {
                TextButton(
                    onClick = {
                        sponsorDetail = null
                        sponsorProblem = null
                    },
                ) { Text(stringResource(Res.string.up_close)) }
            },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 340.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                when {
                    sponsorLoading -> Text(
                        text = stringResource(Res.string.up_loading_short),
                        fontSize = 13.sp,
                        color = scheme.onSurfaceVariant,
                    )
                    sponsorProblem != null -> Text(
                        text = sponsorProblem.orEmpty(),
                        fontSize = 13.sp,
                        color = scheme.error,
                    )
                    else -> sponsorDetail?.let { d ->
                        Text(
                            text = stringResource(Res.string.up_sponsor_total, d.count, moneyText(d.totalExact)),
                            fontSize = 13.sp,
                            color = scheme.onSurface,
                        )
                        Spacer(Modifier.height(8.dp))
                        if (d.entries.isEmpty()) {
                            Text(
                                text = stringResource(Res.string.up_sponsor_empty),
                                fontSize = 12.sp,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                        d.entries.forEach { entry ->
                            Text(
                                text = sponsorEntryLine(entry),
                                fontSize = 12.sp,
                                color = scheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 3.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 封面：主色渐变 + 一层压暗，左上角返回、右上角搜索与更多，底部压着头像与昵称。
 *
 * 没有图片资源，所以「背景图」就是这两层色块：底下那一层是主色到 75% 主色，上面再叠一层
 * 从透明到底部 35% 黑，白字压在下半截也看得清。
 */
@Composable
private fun ProfileCover(
    name: String,
    owner: String,
    onBack: () -> Unit,
    onSearch: () -> Unit,
    onRetry: () -> Unit = {},
    /** 把这个人的名片发给群聊/好友；null 表示当前没有可分享的身份。 */
    onShare: (() -> Unit)? = null,
    /** 上次成功登录/绑定的时间（UTC ISO）；空串不画。 */
    lastSeenAt: String = "",
    /**
     * 这台手机的机型照片（图床位图）；null = 没有图，封面只画渐变。摆右上角，以高度为基准、
     * 宽度按图片自身比例自适应。
     */
    devicePhoto: ImageBitmap? = null,
) {
    val scheme = MaterialTheme.colorScheme
    var moreOpen by remember { mutableStateOf(false) }
    val lastSeenText = lastSeenAt.takeIf { it.isNotBlank() }?.let(::profileLastSeenLabel).orEmpty()
    // 点了封面上的头像照片：整块照片丢给全屏预览（见 [AvatarViewerDialog]）。没设过头像的人不会
    // 走到这里——[PersonAvatar] 只在照片真的画出来之后才可点。
    var photoPreview by remember { mutableStateOf<ImageBitmap?>(null) }
    photoPreview?.let { photo ->
        AvatarViewerDialog(bitmap = photo, name = name, onDismiss = { photoPreview = null })
    }
    Box(modifier = Modifier.fillMaxWidth().height(CoverHeight)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(scheme.primary, scheme.primary.copy(alpha = 0.75f)),
                    ),
                ),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.35f)),
                    ),
                ),
        )
        // 机型照片：封面右上角，以高度为基准、宽度自适应。盖在渐变上、按钮与头像行之下，纯装饰——
        // 没有图就不画，封面照旧是渐变，不占位、不报错。
        devicePhoto?.let { bitmap ->
            Image(
                bitmap = bitmap,
                contentDescription = name,
                // 以高度为基准、宽度按图片自身比例自适应：机型照片多是竖图，写死宽度会把上下
                // 拉得很长、甚至溢出封面；写死高度后宽度随比例收窄，整张图稳在封面里。
                contentScale = ContentScale.FillHeight,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 48.dp, end = 12.dp)
                    .height(DevicePhotoHeight)
                    .clip(RoundedCornerShape(16.dp)),
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlassBarButton(
                glyph = FlGlyphs.chevronBack,
                contentDescription = stringResource(Res.string.up_back),
                onClick = onBack,
            )
            if (lastSeenText.isNotEmpty()) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(Res.string.up_last_seen, lastSeenText),
                    style = FlText.caption2,
                    color = Color.White.copy(alpha = 0.78f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
            GlassBarButton(
                glyph = FlGlyphs.search,
                contentDescription = stringResource(Res.string.up_search),
                onClick = onSearch,
            )
            Spacer(Modifier.width(8.dp))
            Box {
                GlassBarButton(
                    glyph = FlGlyphs.more,
                    contentDescription = stringResource(Res.string.up_more),
                    onClick = { moreOpen = true },
                )
                GlassDropdownMenu(
                    expanded = moreOpen,
                    onDismissRequest = { moreOpen = false },
                    modifier = Modifier.width(180.dp),
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(Res.string.up_share_card)) },
                        leadingIcon = { FlGlyphIcon(glyph = FlGlyphs.link, size = 18.dp) },
                        enabled = onShare != null,
                        onClick = {
                            moreOpen = false
                            onShare?.invoke()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(Res.string.refresh)) },
                        leadingIcon = { FlGlyphIcon(glyph = FlGlyphs.refresh, size = 18.dp) },
                        onClick = {
                            moreOpen = false
                            onRetry()
                        },
                    )
                }
            }
        }
        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 头像整个往下挪半截：上半截在封面上，下半截压进下面的白底。
            Box(modifier = Modifier.offset(y = AvatarHang)) {
                HeroAvatar(
                    name = name,
                    owner = owner,
                    onPhotoClick = { photoPreview = it },
                )
            }
            Spacer(Modifier.width(12.dp))
            // 名字和 ID 之前被垂直居中在整行里，看着比头像还高；往下挪一段，对到头像的中间偏上。
            Column(modifier = Modifier.weight(1f).offset(y = 18.dp)) {
                // 没改过名的人：名字显示成占位条 + 红点（见 AuthorLabel），而不是 `#1000x`。
                AuthorLabel(
                    name = name,
                    style = FlText.headline,
                    color = Color.White,
                    maxLines = 1,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "ID: $owner",
                    style = FlText.footnote,
                    color = Color.White.copy(alpha = 0.6f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 封面上那一个半透明圆钮：黑 24% 的圆底，白图标，和消息页的圆钮同一个尺寸语感。 */
@Composable
private fun GlassBarButton(glyph: FlGlyph, contentDescription: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(GlassButtonSize)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.24f))
            .clickable(onClickLabel = contentDescription, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        FlGlyphIcon(glyph = glyph, size = 18.dp, tint = Color.White)
    }
}

/**
 * 大头像：白色描边圈里放**照片**；没设过头像（或者图还没下下来）就是名字首字。
 *
 * 照片按身份号从图床取（见 [PersonAvatar]）：设过头像的人显示照片，没设过的人落回首字圆，
 * 两态由组件自己决定，这一页不必关心"他到底传没传"。
 */
@Composable
private fun HeroAvatar(
    name: String,
    owner: String,
    /** 点了头像照片：把那张位图交出去做全屏预览。 */
    onPhotoClick: (ImageBitmap) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(AvatarSize)
            .clip(CircleShape)
            .background(Color.White)
            .padding(AvatarRing),
        contentAlignment = Alignment.Center,
    ) {
        PersonAvatar(
            name = name,
            owner = owner,
            size = AvatarSize - AvatarRing * 2,
            // 首字圆沿用原来那个主色底：图没到的那一帧不能是一块灰。
            background = scheme.primary.copy(alpha = 0.9f),
            letterColor = Color.White,
            letterStyle = FlText.title1,
            onPhotoClick = onPhotoClick,
        )
    }
}

/** 一行四个数字：等宽四列，数字在上、灰标签在下；后三格能点（关注 / 粉丝 / 卸载）。 */
@Composable
private fun ProfileStats(
    votes: Int?,
    following: Int?,
    followers: Int?,
    uninstalled: Int?,
    onOpenFollowing: () -> Unit,
    onOpenFollowers: () -> Unit,
    onOpenUninstalled: () -> Unit,
) {
    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        ProfileStat(
            value = votes ?: 0,
            unknown = votes == null,
            label = stringResource(Res.string.up_stat_votes),
            modifier = Modifier.weight(1f),
        )
        ProfileStat(
            value = following ?: 0,
            unknown = following == null,
            label = stringResource(Res.string.up_stat_following),
            modifier = Modifier.weight(1f).clickable(onClick = onOpenFollowing),
        )
        ProfileStat(
            value = followers ?: 0,
            unknown = followers == null,
            label = stringResource(Res.string.up_stat_followers),
            modifier = Modifier.weight(1f).clickable(onClick = onOpenFollowers),
        )
        ProfileStat(
            value = uninstalled ?: 0,
            unknown = uninstalled == null,
            label = stringResource(Res.string.up_stat_uninstalled),
            modifier = Modifier.weight(1f).clickable(onClick = onOpenUninstalled),
        )
    }
}

@Composable
private fun ProfileStat(value: Int, label: String, modifier: Modifier = Modifier, unknown: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = if (unknown) "—" else "$value",
            style = FlText.headline,
            fontWeight = FontWeight.Bold,
            color = scheme.onSurface,
            maxLines = 1,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            style = FlText.caption2,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/**
 * 主页的称号行：这个人现在挂着的称号横着排一排，末尾一颗「查看全部」。
 *
 * 整行点一下进称号页——那里有每一枚的条件与这个人的进度；主页这一行只负责"他有什么"，
 * 不在这里展开条件（那会把封面下面挤成一张说明表）。没有称号、或者还不知道 owner 时整块不占位置。
 */
@Composable
private fun ProfileTitlesRow(
    titles: List<UserTitle>,
    owner: String,
    onOpenTitles: (String) -> Unit,
    onOpenSponsor: (String) -> Unit,
) {
    if (titles.isEmpty() || owner.isEmpty()) return
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .clickable(onClickLabel = stringResource(Res.string.up_view_titles)) { onOpenTitles(owner) }
            .padding(horizontal = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        titles.forEach { title ->
            // 「赞助者」单独点：直接看他赞助过什么（金额、时间、留言），别的称号进称号页。
            TitleChip(
                title = title,
                fontSize = 10.sp,
                modifier = Modifier.clickable(
                    onClickLabel = if (title.key == "sponsor") stringResource(Res.string.up_sponsors) else stringResource(Res.string.up_view_titles),
                ) {
                    if (title.key == "sponsor") onOpenSponsor(owner) else onOpenTitles(owner)
                },
            )
        }
        Text(
            text = stringResource(Res.string.up_see_all),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

/**
 * 简介区：本人写过的那句话，或「这个人很懒」的灰字占位，下面跟着「IP：某省」小灰标。
 *
 * bio 与占位二选一：有简介就放开多行写，颜色用 onSurface；没有时保持原来的灰字。
 * 改简介的入口已经搬到「编辑资料」页（见 [ProfileScreen]），这一行只读，不再放笔。
 *
 * [ipRegion] 是后端算好的省/州名，还没查出来就是空串，那时照旧显示「未知」——这一行从来不空着，
 * 空着会让人以为界面坏了。
 */
@Composable
private fun ProfileBio(
    bio: String,
    deviceLabel: String,
    problem: String?,
    /**
     * 上一次从哪来，后端算好的省/州名。空串表示后端还没查出来——那台机器可能是在一个
     * 拿不到真实出口 IP 的网络里装的，或者刚装上还没轮到 cron 那一分钟。
     */
    ipRegion: String = "",
    /** 他那台手机的 `ANDROID_ID`；空串 = 没上报过（旧版本）。 */
    androidId: String = "",
    /** `androidId` 为空时的兜底：设备键前 16 位，老客户端也有。 */
    deviceKeyShort: String = "",
    /** 这个人设过身份密码没有。 */
    hasPassword: Boolean = false,
    /** 最近一次登录上报的客户端版本号；空串表示旧客户端没有上报。 */
    appVersion: String = "",
    /** 最近一次登录上报的客户端通道：stable / beta / dev；空串表示旧客户端没有上报。 */
    appChannel: String = "",
    /** 最近一次登录上报的开发版构建号（如 dev 2466 里的 2466）；空串或 0 表示没有。 */
    appBuild: String = "",
) {
    val scheme = MaterialTheme.colorScheme
    // 「未知」取一次，两条灰字都用它：`ifBlank {}` 里不适合再调 stringResource。
    val unknownText = stringResource(Res.string.up_unknown)
    val channel = appChannel.trim().lowercase()
    val channelText = when (channel) {
        "stable" -> stringResource(Res.string.update_channel_stable)
        "dev" -> stringResource(Res.string.update_channel_dev)
        "beta" -> stringResource(Res.string.up_channel_beta)
        else -> ""
    }
    val buildText = appBuild.trim()
    val devBuildSuffix = if (channel == "dev" && buildText.isNotEmpty() && buildText != "0") {
        " (dev $buildText)"
    } else {
        ""
    }
    val versionText = listOf(channelText, appVersion.trim().ifBlank { unknownText })
        .filter { it.isNotBlank() }
        .joinToString(" ") + devBuildSuffix
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            if (bio.isNotBlank()) {
                Text(
                    text = bio,
                    style = FlText.subheadline,
                    color = scheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
            } else {
                Text(
                    text = stringResource(Res.string.up_empty_bio),
                    style = FlText.footnote,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            // 模板里别把中文直接拼在 `$` 后面：Kotlin 会把紧跟着的汉字当成标识符的一部分
            // （`"$ipRegion未知"` 会被读成变量 `ipRegion未知`），所以这里用 `${}` 括起来。
            text = stringResource(Res.string.up_ip, ipRegion.ifBlank { stringResource(Res.string.up_unknown) }),
            style = FlText.caption2,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier
                .clip(RoundedCornerShape(4.dp))
                .background(scheme.surfaceContainerHighest)
                .padding(horizontal = 6.dp, vertical = 2.dp),
        )
        if (deviceLabel.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(Res.string.up_device, deviceLabel),
                style = FlText.caption2,
                color = scheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(Res.string.app_version, versionText),
            style = FlText.caption2,
            color = scheme.onSurfaceVariant,
        )
        // 他那台手机的 ANDROID_ID：和设备键同源，共用身份的两个人对一对就知道了。
        // 老客户端没上报 ANDROID_ID，就用设备键前 16 位兜底——那个值从第一天起就有。
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = when {
                    androidId.isNotBlank() -> stringResource(Res.string.up_android_id, androidId)
                    deviceKeyShort.isNotBlank() -> stringResource(Res.string.up_device_key, deviceKeyShort)
                    else -> stringResource(Res.string.up_android_id, unknownText)
                },
                style = FlText.caption2,
                color = scheme.onSurfaceVariant,
            )
            // 设过身份密码的人挂一枚小标：他重装/换机也能自己认回号，不必再找人处理。
            if (hasPassword) {
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(Res.string.up_password_set),
                    style = FlText.caption2,
                    color = scheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(scheme.primary.copy(alpha = 0.12f))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
        }
        if (problem != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = problem,
                style = FlText.caption2,
                color = scheme.outline,
            )
        }
    }
}

/**
 * 关注 + 私信：左边整宽的关注按钮（红底白字，已关注换灰底描边），右边一个方形的私信钮。
 *
 * [busy] 是上一条关注请求还没回来：这时按钮不重复发请求，只把字换成「处理中」。
 *
 * [isSelf] 为真（看的是自己的主页）时整行只留一颗「编辑资料」：关注自己没有意义，私聊自己
 * 只是跟自己开一个会话，名片递给自己也不该出现在这里。那颗按钮落到改名换头像那一页
 * （[onEditProfile]）。
 */
@Composable
private fun ProfileActionRow(
    following: Boolean,
    busy: Boolean,
    onToggleFollow: () -> Unit,
    onOpenChat: () -> Unit,
    /** 把这个人的名片发给谁；null 表示这一处不提供（比如自己都还没有身份）。 */
    onShare: (() -> Unit)? = null,
    /** 这是自己的主页。 */
    isSelf: Boolean = false,
    /** [isSelf] 时那颗「编辑资料」的出口。 */
    onEditProfile: () -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    if (isSelf) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(FollowHeight)
                    .clip(ActionShape)
                    .background(scheme.surfaceContainerHigh)
                    .border(1.dp, scheme.outlineVariant, ActionShape)
                    .clickable(onClick = onEditProfile),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(Res.string.up_edit_profile),
                    style = FlText.callout,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface,
                    maxLines = 1,
                )
            }
        }
        return
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .height(FollowHeight)
                .clip(ActionShape)
                .then(
                    if (following) {
                        Modifier
                            .background(scheme.surfaceContainerHigh)
                            .border(1.dp, scheme.outlineVariant, ActionShape)
                    } else {
                        Modifier.background(UnreadRed)
                    },
                )
                .clickable(onClick = onToggleFollow),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = when {
                    busy -> stringResource(Res.string.up_processing)
                    following -> stringResource(Res.string.up_following)
                    else -> stringResource(Res.string.up_follow)
                },
                style = FlText.callout,
                fontWeight = FontWeight.Bold,
                color = if (following) scheme.onSurfaceVariant else Color.White,
                maxLines = 1,
            )
        }
        Box(
            modifier = Modifier
                .width(MessageButtonWidth)
                .height(FollowHeight)
                .clip(ActionShape)
                .background(scheme.surfaceContainerHigh)
                .clickable(onClick = onOpenChat),
            contentAlignment = Alignment.Center,
        ) {
            FlGlyphIcon(glyph = FlGlyphs.send, size = 20.dp, tint = scheme.onSurface)
        }
        // 名片：和私信钮同形，放在它右边。图标用「链接」，因为它做的事就是把人递出去。
        if (onShare != null) {
            Box(
                modifier = Modifier
                    .width(MessageButtonWidth)
                    .height(FollowHeight)
                    .clip(ActionShape)
                    .background(scheme.surfaceContainerHigh)
                    .clickable(onClick = onShare),
                contentAlignment = Alignment.Center,
            ) {
                FlGlyphIcon(glyph = FlGlyphs.link, size = 20.dp, tint = scheme.onSurface)
            }
        }
    }
}

/** 三栏页签：「作品 N ▾」「收藏 N」「评论 N」；选中的那一栏加粗，下面压一条红下划线。 */
@Composable
private fun ProfileTabs(
    planCount: Int?,
    savedCount: Int,
    /** 评论数：null 表示那一栏还没读过，标题里就不带数字。 */
    commentCount: Int? = null,
    selected: ProfileTab,
    onSelect: (ProfileTab) -> Unit,
) {
    Row(modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
        ProfileTabCell(
            label = planCount?.let { stringResource(Res.string.up_tab_works, it) }
                ?: stringResource(Res.string.up_tab_works_plain),
            selected = selected == ProfileTab.Plans,
            onClick = { onSelect(ProfileTab.Plans) },
            modifier = Modifier.weight(1f),
        )
        ProfileTabCell(
            label = if (savedCount > 0) stringResource(Res.string.up_tab_saved, savedCount) else stringResource(Res.string.up_tab_saved_plain),
            selected = selected == ProfileTab.Favorites,
            onClick = { onSelect(ProfileTab.Favorites) },
            modifier = Modifier.weight(1f),
        )
        ProfileTabCell(
            label = if (commentCount != null) stringResource(Res.string.up_tab_comments, commentCount) else stringResource(Res.string.up_tab_comments_plain),
            selected = selected == ProfileTab.Comments,
            onClick = { onSelect(ProfileTab.Comments) },
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ProfileTabCell(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier.clickable(onClick = onClick).padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = label,
            style = FlText.subheadline,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) scheme.onSurface else scheme.onSurfaceVariant,
            maxLines = 1,
        )
        Spacer(Modifier.height(6.dp))
        // 没选中也占着这条位置，免得选中时整行跳一下。
        Box(
            modifier = Modifier
                .width(TabUnderlineWidth)
                .height(2.dp)
                .background(
                    color = if (selected) UnreadRed else Color.Transparent,
                    shape = RoundedCornerShape(1.dp),
                ),
        )
    }
}

/** 空态：整行居中一句灰字。 */
@Composable
private fun ProfileEmptyNote(text: String, onRetry: (() -> Unit)? = null) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 44.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = text,
            style = FlText.footnote,
            color = scheme.onSurfaceVariant,
        )
        onRetry?.let { retry ->
            TextButton(onClick = retry) {
                Text(stringResource(Res.string.refresh))
            }
        }
    }
}

/**
 * 列表尾巴上那一行「加载更多评论」：整行可点，不加边框。
 *
 * 用点一下而不是滚动到底自动拉：「最近评论」一栏的下一页便宜，但自动拉会在网格里连发好几页，
 * 而且这个页面本来就只画最近那几十条，让人自己决定要不要往下翻更直白。
 */
@Composable
private fun ProfileMoreNote(text: String, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = FlText.footnote,
            color = scheme.primary,
            maxLines = 1,
        )
    }
}

/**
 * 主页顶栏的上次上线文案：近的写「多久前」，同时带上「几月几号」；更早的只写日期。
 * 时间解析不了就返回空串，不编一个时间。
 */
@OptIn(ExperimentalTime::class)
private fun profileLastSeenLabel(iso: String): String {
    val at = BeijingTime.instantOf(iso) ?: return ""
    val nowMs = currentTimeMillis()
    val elapsed = (nowMs - at.toEpochMilliseconds()).coerceAtLeast(0L)
    val relative = when {
        elapsed < 60_000L -> "刚刚"
        elapsed < 3_600_000L -> "${elapsed / 60_000L}分钟前"
        elapsed < 86_400_000L -> "${elapsed / 3_600_000L}小时前"
        elapsed < 30L * 86_400_000L -> "${elapsed / 86_400_000L}天前"
        else -> ""
    }
    val local = at.toLocalDateTime(BeijingTime.zone)
    val current = kotlin.time.Instant.fromEpochMilliseconds(nowMs).toLocalDateTime(BeijingTime.zone)
    val date = local.date.toString()
    val month = date.substring(5, 7).toInt()
    val day = date.substring(8).toInt()
    val dateText = if (local.date.year == current.date.year) {
        "${month}月${day}日"
    } else {
        "${local.date.year}年${month}月${day}日"
    }
    return if (relative.isEmpty()) dateText else "$relative · $dateText"
}

/**
 * 这一栏读失败的原因；null 表示这一次问到了。
 *
 * 和消息页同一个读法：网络没通和后端拒绝分开说，但都不抛异常——[PlanRepository] 那几个读方法
 * 失败时就是空列表加上这两位标志。
 */
private fun profileCommentsProblem(
    repository: PlanRepository,
    networkText: String,
    backendFormat: String,
): String? = when {
    repository.lastFailureWasNetwork -> networkText
    !repository.lastError.isNullOrBlank() -> backendFormat.replace("%1\$s", repository.lastError ?: "")
    else -> null
}

/**
 * 金额写成页面上的样子：整数不带小数点（`10`），有角有分才补上（`8.8`、`8.85`）。
 *
 * commonMain 里没有 `String.format`，KMP 上只能自己拼（与 `SponsorStore` 里那份同一个算法）。
 */
private fun moneyText(value: Double): String {
    val cents = kotlin.math.round(value * 100).toLong()
    val whole = cents / 100
    val frac = (cents % 100).toInt()
    return when {
        frac == 0 -> whole.toString()
        frac % 10 == 0 -> "$whole.${frac / 10}"
        frac < 10 -> "$whole.0$frac"
        else -> "$whole.$frac"
    }
}

/** 赞助明细的一行：金额或 token 数 · 日期 · 留言。 */
@Composable
private fun sponsorEntryLine(entry: SponsorDetailEntry): String = buildString {
    if (entry.amountExact > 0.0) {
        append("¥${moneyText(entry.amountExact)}")
    } else if (entry.tokenCount > 0) {
        append("${entry.tokenCount} token")
    } else {
        append(if (entry.kind == "ai") stringResource(Res.string.up_sponsor_token) else stringResource(Res.string.up_sponsor_other))
    }
    if (entry.createdAt.length >= 10) append(" · ${entry.createdAt.take(10)}")
    if (entry.note.isNotBlank()) append(" · ${entry.note}")
}
