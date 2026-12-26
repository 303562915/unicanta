package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PlaylistAddCheck
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Tune
import io.github.samolego.canta.ui.component.GlassDropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.samolego.canta.core.PrivilegeKind
import io.github.samolego.canta.core.SystemizeOutcome
import io.github.samolego.canta.data.app.AppBadgeInfo
import io.github.samolego.canta.data.app.AppInfo
import io.github.samolego.canta.data.app.CapabilityVerdict
import io.github.samolego.canta.data.app.PackageCapability
import io.github.samolego.canta.data.app.capabilityOf
import io.github.samolego.canta.data.bloat.BloatData
import io.github.samolego.canta.data.cache.ScreenCache
import io.github.samolego.canta.data.cache.stableMerge
import kotlinx.serialization.Serializable
import io.github.samolego.canta.data.community.AppNoteStore
import io.github.samolego.canta.data.community.AppReview
import io.github.samolego.canta.data.community.AppSavedStore
import io.github.samolego.canta.data.community.FavoriteKind
import io.github.samolego.canta.data.community.FavoriteUpdateStore
import io.github.samolego.canta.data.community.COMMENT_KIND_APP
import io.github.samolego.canta.data.community.appFavoriteVersion
import io.github.samolego.canta.data.community.commentCacheAllowed
import io.github.samolego.canta.data.community.commentCacheViewerSegment
import io.github.samolego.canta.data.community.commentDiskCacheKeyFor
import io.github.samolego.canta.data.community.CommunityPlan
import io.github.samolego.canta.data.community.DescriptionFix
import io.github.samolego.canta.data.community.PackageAdditionsRepository
import io.github.samolego.canta.data.community.PackageAddition
import io.github.samolego.canta.data.community.PackageVerdict
import io.github.samolego.canta.data.community.PackageVotes
import io.github.samolego.canta.data.community.PlanComment
import io.github.samolego.canta.data.community.LevelFixResult
import io.github.samolego.canta.data.community.LevelFixRepository
import io.github.samolego.canta.data.community.StampSummary
import io.github.samolego.canta.data.community.PlanRepository
import io.github.samolego.canta.data.community.SocialRepository
import io.github.samolego.canta.data.community.Conversation
import io.github.samolego.canta.data.community.ShareCard
import io.github.samolego.canta.data.community.FIRST_REPLY_BATCH
import io.github.samolego.canta.data.community.NEXT_REPLY_BATCH
import io.github.samolego.canta.data.community.threadOf
import io.github.samolego.canta.data.community.threads
import io.github.samolego.canta.data.community.withAnchorFirst
import io.github.samolego.canta.data.community.updatedComment
import io.github.samolego.canta.data.recommend.RecommendedApp
import io.github.samolego.canta.data.recommend.Recommendations
import io.github.samolego.canta.ui.component.AppBadge
import io.github.samolego.canta.ui.component.BadgeImpact
import io.github.samolego.canta.ui.component.BadgeImpactTag
import io.github.samolego.canta.ui.component.BadgeImpactTags
import io.github.samolego.canta.ui.component.badgeImpacts
import io.github.samolego.canta.ui.component.badgeRiskSummary
import io.github.samolego.canta.ui.component.AppIconImage
import io.github.samolego.canta.ui.component.CommentComposer
import io.github.samolego.canta.ui.component.dismissInputOnTap
import io.github.samolego.canta.ui.component.PersonAvatar
import io.github.samolego.canta.ui.component.PackageLibraryCard
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.ui.component.ShareSheet
import io.github.samolego.canta.ui.component.ShareSheetChannel
import io.github.samolego.canta.ui.component.StampMark
import io.github.samolego.canta.ui.component.commentThreads
import io.github.samolego.canta.ui.component.CantaDialog
import io.github.samolego.canta.ui.dialog.PackageReportDialog
import io.github.samolego.canta.ui.fl.FlGlyphs
import io.github.samolego.canta.ui.fl.FlTopBarCompactHeight
import io.github.samolego.canta.ui.fl.FlSurfaceLevel
import io.github.samolego.canta.ui.fl.FlText
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.app_fix_agree
import io.github.samolego.canta.generated.resources.delete
import io.github.samolego.canta.generated.resources.cancel
import io.github.samolego.canta.generated.resources.description_source
import io.github.samolego.canta.generated.resources.description_translated_source
import io.github.samolego.canta.generated.resources.app_agreed
import io.github.samolego.canta.generated.resources.app_all_models
import io.github.samolego.canta.generated.resources.app_android_app
import io.github.samolego.canta.generated.resources.app_can_remove
import io.github.samolego.canta.generated.resources.app_cannot_remove
import io.github.samolego.canta.generated.resources.app_cap_allowed
import io.github.samolego.canta.generated.resources.app_cap_blocked
import io.github.samolego.canta.generated.resources.app_close
import io.github.samolego.canta.generated.resources.app_comments_empty
import io.github.samolego.canta.generated.resources.app_comments_loading_inline
import io.github.samolego.canta.generated.resources.app_comments_load_failed
import io.github.samolego.canta.generated.resources.app_comments_heading
import io.github.samolego.canta.generated.resources.app_comments_note
import io.github.samolego.canta.generated.resources.app_comments_yours
import io.github.samolego.canta.generated.resources.app_save_a11y
import io.github.samolego.canta.generated.resources.app_unsave_a11y
import io.github.samolego.canta.generated.resources.app_copy_package
import io.github.samolego.canta.generated.resources.app_delete_comment
import io.github.samolego.canta.generated.resources.app_delete_comment_body
import io.github.samolego.canta.generated.resources.app_disagreed
import io.github.samolego.canta.generated.resources.app_fix_by
import io.github.samolego.canta.generated.resources.app_fix_by_anon
import io.github.samolego.canta.generated.resources.app_got_it
import io.github.samolego.canta.generated.resources.app_in_plans_a11y
import io.github.samolego.canta.generated.resources.app_level_failed
import io.github.samolego.canta.generated.resources.app_library_added
import io.github.samolego.canta.generated.resources.app_no_identity
import io.github.samolego.canta.generated.resources.app_no_system_data
import io.github.samolego.canta.generated.resources.app_no_votes
import io.github.samolego.canta.generated.resources.app_other_models
import io.github.samolego.canta.generated.resources.app_pager
import io.github.samolego.canta.generated.resources.app_plan_meta
import io.github.samolego.canta.generated.resources.app_plans_community
import io.github.samolego.canta.generated.resources.app_plans_community_empty
import io.github.samolego.canta.generated.resources.app_plans_community_sub
import io.github.samolego.canta.generated.resources.app_plans_counts
import io.github.samolego.canta.generated.resources.app_plans_loading
import io.github.samolego.canta.generated.resources.app_plans_loading_community
import io.github.samolego.canta.generated.resources.app_plans_loading_model
import io.github.samolego.canta.generated.resources.app_plans_model_empty
import io.github.samolego.canta.generated.resources.app_plans_model_sub
import io.github.samolego.canta.generated.resources.app_plans_none
import io.github.samolego.canta.generated.resources.app_plans_this_model
import io.github.samolego.canta.generated.resources.app_recommend_swap
import io.github.samolego.canta.generated.resources.app_removable
import io.github.samolego.canta.generated.resources.app_restore
import io.github.samolego.canta.generated.resources.app_risk_bootloop
import io.github.samolego.canta.generated.resources.app_risk_deps
import io.github.samolego.canta.generated.resources.app_scope_all
import io.github.samolego.canta.generated.resources.app_scope_device
import io.github.samolego.canta.generated.resources.app_scope_system
import io.github.samolego.canta.generated.resources.app_section_about
import io.github.samolego.canta.generated.resources.app_section_desc_fix
import io.github.samolego.canta.generated.resources.app_section_fix
import io.github.samolego.canta.generated.resources.app_section_level_fix
import io.github.samolego.canta.generated.resources.app_share_a11y
import io.github.samolego.canta.generated.resources.app_share_link
import io.github.samolego.canta.generated.resources.store_copy_content
import io.github.samolego.canta.generated.resources.app_shared
import io.github.samolego.canta.generated.resources.app_state_disabled
import io.github.samolego.canta.generated.resources.app_state_installed
import io.github.samolego.canta.generated.resources.app_state_uninstalled
import io.github.samolego.canta.generated.resources.app_state_unknown
import io.github.samolego.canta.generated.resources.app_system_app
import io.github.samolego.canta.generated.resources.app_take_a_look
import io.github.samolego.canta.generated.resources.app_this_device
import io.github.samolego.canta.generated.resources.app_total_votes
import io.github.samolego.canta.generated.resources.app_uninstall
import io.github.samolego.canta.generated.resources.app_unknown_votes
import io.github.samolego.canta.generated.resources.app_vote_failed
import io.github.samolego.canta.generated.resources.app_vote_failed_hint
import io.github.samolego.canta.generated.resources.app_vote_no
import io.github.samolego.canta.generated.resources.app_vote_unknown
import io.github.samolego.canta.generated.resources.app_vote_yes
import io.github.samolego.canta.generated.resources.app_voted
import io.github.samolego.canta.generated.resources.app_votes_needed
import io.github.samolego.canta.generated.resources.app_votes_loading
import io.github.samolego.canta.generated.resources.app_votes_load_failed
import io.github.samolego.canta.generated.resources.app_voting
import io.github.samolego.canta.generated.resources.systemize_action
import io.github.samolego.canta.generated.resources.systemize_confirm
import io.github.samolego.canta.generated.resources.systemize_confirm_body
import io.github.samolego.canta.generated.resources.systemize_failed_title
import io.github.samolego.canta.generated.resources.systemize_ready_body
import io.github.samolego.canta.generated.resources.systemize_ready_title
import io.github.samolego.canta.generated.resources.systemize_reboot_later
import io.github.samolego.canta.generated.resources.systemize_reboot_now
import io.github.samolego.canta.generated.resources.systemize_rebooting
import io.github.samolego.canta.generated.resources.systemize_revert_action
import io.github.samolego.canta.generated.resources.systemize_revert_confirm
import io.github.samolego.canta.generated.resources.systemize_revert_confirm_body
import io.github.samolego.canta.generated.resources.systemize_revert_ready_body
import io.github.samolego.canta.generated.resources.systemize_revert_ready_title
import io.github.samolego.canta.generated.resources.systemize_revert_running
import io.github.samolego.canta.generated.resources.systemize_revert_title
import io.github.samolego.canta.generated.resources.systemize_running
import io.github.samolego.canta.generated.resources.systemize_title
import io.github.samolego.canta.generated.resources.common_more
import io.github.samolego.canta.generated.resources.plan_send_failed
import io.github.samolego.canta.generated.resources.plan_send_failed_hint
import io.github.samolego.canta.generated.resources.posts_anon
import org.jetbrains.compose.resources.stringResource
import io.github.samolego.canta.ui.fl.colorOf
import io.github.samolego.canta.util.DeviceProfile
import io.github.samolego.canta.util.IdentitySetup
import io.github.samolego.canta.util.currentTimeMillis
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Green for "the phone was fine without it", the colour of a pass. */
private val CAN_REMOVE = Color(0xFF2FA84F)

/** Red for "removing it broke something". */
private val CANNOT_REMOVE = Color(0xFFE0453B)

/** Height of the two-sided vote bar. */
private val VOTE_BAR = 10.dp

/**
 * 列表里「评论 · N」那一行的位置：0 是这张卡的 hero，「评论」的段标题紧接在它后面。
 *
 * 从互动消息 / 我的评论点一条评论进来时滚到这里——应用页的头部比一屏还长，不滚过去的话，
 * 读者点完还得自己滑半天才看见自己那条。
 */
private const val COMMENT_SECTION_INDEX = 1

/**
 * 这一页上一次画出来的那些东西：两边的票数、本机投的哪一边、评论、描述修正、抽屉里的方案。
 *
 * 只放画一屏要用的只读数据，不放 `MutableState` / 协程 / 回调：这份快照要跨 Composable 实例活着，
 * 而 `remember` 出来的状态属于某一个实例，把它存进进程级缓存等于把上一页的执行挂到下一页上。
 * 本机自己写的那些评论（[AppNoteStore]）也不在里面——它在本地，读一次比查缓存还快，也不算旧。
 */
@Serializable
private data class AppDetailSnapshot(
    val votes: PackageVotes,
    val mine: PackageVerdict?,
    val comments: List<PlanComment>,
    val fixes: List<DescriptionFix>,
    val relatedPlans: List<CommunityPlan>,
    /** 全社区（不分机型）收了这个包的方案：抽屉的第二部分。 */
    val widerPlans: List<CommunityPlan> = emptyList(),
)

/**
 * 这一屏在进程缓存里的槽位。
 *
 * 键里带查看者：快照里的评论含 `liked` / 作者态，这些都是按身份算的；只按包名分份会让换号后的
 * 首帧先画出上一个人的红心。匿名单独一格（[commentCacheViewerSegment]）。
 */
private fun appDetailCacheKey(packageName: String, viewer: String, token: String): String? =
    if (!commentCacheAllowed(viewer, token)) null
    else "screen:appdetail:$packageName:${commentCacheViewerSegment(viewer)}"

/**
 * 描述修正被撤回 / 删除后调用：丢掉这一包在应用详情页的内存暖缓存与落盘快照。
 * 下一次回到详情页会重新拉修正列表，而不是在 60 秒窗口里继续画出已经删掉的那一条。
 */
internal fun forgetAppDetailFixes(packageName: String) {
    if (packageName.isEmpty()) return
    AppDetailCache.forget(packageName)
    ScreenCache.removeWithPrefix("screen:appdetail:$packageName:")
}

/**
 * 详情抽屉那几个读接口的「新鲜期」。
 *
 * 打开详情是这一屏最频繁的动作——点开一个应用、返回、再点下一个，刚才看过的那一页很快又被点回来，
 * 每回都串行发四个请求（票数、我的票、评论、描述修正），线上量就是这么堆出来的。
 *
 * 60 秒的理由：这些数字一分钟里不会有人去质疑；而「来回翻列表」这一串重复打开全在几十秒内，60 秒
 * 足以把它们全兜住。再长就有实际代价了——投完票、别人留言之后看不出变化；所以真正要求立刻变的那几处
 * 自己会打破 TTL（投票见 `castVote`，发评论 / 点赞 / 删评论见各自的写路径），不靠这个时长兜着。
 */
private const val DETAIL_TTL_MILLIS = 60_000L

/**
 * 一条 TTL 记录：四组结果 + 它们的时间；抽屉里那批方案另记一个时间。
 *
 * 每组都是可空的，因为「这一次没拿到」和「拿到了一个空」不一样：失败的那一组不写进来（留 null），
 * 命中时那一块就不动，等于屏幕上「失败的那一块保留旧值」。方案的时间单独记，是它由另一个 effect 拉，
 * 共用一个时间戳会让先成功的那一组被后失败的那一组顶成过期。
 */
private data class AppDetailCacheEntry(
    val votes: PackageVotes? = null,
    val mine: PackageVerdict? = null,
    val comments: List<PlanComment>? = null,
    val fixes: List<DescriptionFix>? = null,
    val at: Long = 0L,
    val votesAt: Long = 0L,
    val commentsAt: Long = 0L,
    val plans: List<CommunityPlan>? = null,
    val plansAt: Long = 0L,
    /** 全社区（不分机型）那一批：和本机型分开记，两趟请求互相不覆盖。 */
    val widerPlans: List<CommunityPlan>? = null,
    val widerAt: Long = 0L,
)

/**
 * 详情抽屉那几个读接口的进程内 TTL 缓存，特意和 [ScreenCache] 分开。
 *
 * [ScreenCache] 回答的是「这一屏上一次画成什么样」，它没有新鲜度——有它照样得把四个请求再发一遍，
 * 那正是要省掉的东西。这里回答的是另一个问题：「这些数字还新不新」。所以它只在内存里：时间戳跨
 * 进程重启没有意义，冷启动该问的还得问。
 *
 * 只按包名分份：本机身份（`voter`）换掉就等于清数据重装，进程也重启了，理由同 [appDetailCacheKey]。
 */
private object AppDetailCache {

    /** 最多记这么多个包名；再写就按时间挤掉最久没更新过的那一条，别让浏览记录无限涨。 */
    private const val MAX_ENTRIES = 50

    private val records = mutableMapOf<String, AppDetailCacheEntry>()

    /**
     * 缓存键：包名 + 机型 + 身份。
     *
     * 光用包名不够。这四个查询里 `packageVotes` / `plansFor` 是**按机型**算的，
     * `myPackageVote` / `appComments` / `descriptionFixes` 是**按身份**算的；而调用方的这三样
     * 都是首帧之后才异步到位的（`appProfile` / `appVoter` 在 `CantaApp` 里由 `LaunchedEffect` 填）。
     * 只按包名分份的话，首帧那趟用「空机型 + 空身份」问到的结果会占住这个键，第二趟（参数到位、
     * effect 重跑）直接命中缓存返回——于是票数按空机型算、「我的票」退回本机笔记，还冻 60 秒。
     * 把三者并进键，参数到位就是一次自然 miss，该重取就重取。
     */
    fun tag(packageName: String, profile: DeviceProfile?, voter: String): String =
        "$packageName|${profile?.model.orEmpty()}|${profile?.rom.orEmpty()}|${profile?.romVersion ?: 0}|$voter"

    /** 某条描述修正被撤回 / 删除后，把这个包的所有详情缓存丢掉，下次进页面重新拉。 */
    fun forget(packageName: String) {
        val prefix = "$packageName|"
        records.keys.filter { it.startsWith(prefix) }.forEach(records::remove)
    }

    /** 这四个查询还新鲜就返回那一条，调用方一个请求都不发；过期或者没记过返回 null。 */
    fun freshDetail(tag: String): AppDetailCacheEntry? =
        records[tag]?.takeIf { isFresh(it.at) }

    fun freshVotes(tag: String): PackageVotes? = records[tag]?.takeIf { isFresh(it.votesAt) }?.votes
    fun freshComments(tag: String): List<PlanComment>? = records[tag]?.takeIf { isFresh(it.commentsAt) }?.comments

    /** 抽屉里的方案；失败过的不记，所以这里拿到的一定是问成功过的那一份。 */
    fun freshPlans(tag: String): List<CommunityPlan>? =
        records[tag]?.takeIf { it.plans != null && isFresh(it.plansAt) }?.plans

    /** 全社区那一批；同样只在问成功过时才有值。 */
    fun freshWiderPlans(tag: String): List<CommunityPlan>? =
        records[tag]?.takeIf { it.widerPlans != null && isFresh(it.widerAt) }?.widerPlans

    /**
     * 把这一次真的拿到的组写进缓存；传 null 的组保持上一条里的值（第一次就是空着）。
     *
     * [mineLoaded] 单独一个参数：`mine` 的 null 本身就是「这台手机还没投过票」，和「这一次没问到」
     * 是两件事，光看值分不出来。
     *
     * 时间戳只在**真有一组拿到东西**时才往前推。四组全挂（断网、额度打满）时保持旧时间戳：
     * 否则下一次打开这一页会命中一份「什么都没拿到」的缓存，60 秒内连重试都没有，
     * 屏幕上就一直停在空白或上一条旧值上——那比多问一次贵得多。
     */
    fun putDetail(
        tag: String,
        votes: PackageVotes? = null,
        mine: PackageVerdict? = null,
        mineLoaded: Boolean = false,
        comments: List<PlanComment>? = null,
        fixes: List<DescriptionFix>? = null,
    ) {
        val previous = records[tag]
        val touched = votes != null || mineLoaded || comments != null || fixes != null
        records[tag] = AppDetailCacheEntry(
            votes = votes ?: previous?.votes,
            mine = if (mineLoaded) mine else previous?.mine,
            comments = comments ?: previous?.comments,
            fixes = fixes ?: previous?.fixes,
            at = if (touched) currentTimeMillis() else (previous?.at ?: 0L),
            votesAt = if (votes != null) currentTimeMillis() else (previous?.votesAt ?: 0L),
            commentsAt = if (comments != null) currentTimeMillis() else (previous?.commentsAt ?: 0L),
            plans = previous?.plans,
            plansAt = previous?.plansAt ?: 0L,
            widerPlans = previous?.widerPlans,
            widerAt = previous?.widerAt ?: 0L,
        )
        trim()
    }

    /** 方案这一组单独写：它由另一个 effect 拉，时间戳不能和上面四个共用（见 [AppDetailCacheEntry]）。 */
    fun putPlans(tag: String, plans: List<CommunityPlan>) {
        val previous = records[tag]
        records[tag] = AppDetailCacheEntry(
            votes = previous?.votes,
            mine = previous?.mine,
            comments = previous?.comments,
            fixes = previous?.fixes,
            at = previous?.at ?: 0L,
            votesAt = previous?.votesAt ?: 0L,
            commentsAt = previous?.commentsAt ?: 0L,
            plans = plans,
            plansAt = currentTimeMillis(),
            widerPlans = previous?.widerPlans,
            widerAt = previous?.widerAt ?: 0L,
        )
        trim()
    }

    /** A section-only update keeps data and freshness timestamps for unrelated queries untouched. */
    fun putComments(tag: String, comments: List<PlanComment>) {
        val previous = records[tag]
        records[tag] = AppDetailCacheEntry(
            votes = previous?.votes,
            mine = previous?.mine,
            comments = comments,
            fixes = previous?.fixes,
            at = previous?.at ?: 0L,
            votesAt = previous?.votesAt ?: 0L,
            commentsAt = currentTimeMillis(),
            plans = previous?.plans,
            plansAt = previous?.plansAt ?: 0L,
            widerPlans = previous?.widerPlans,
            widerAt = previous?.widerAt ?: 0L,
        )
        trim()
    }

    /** 全社区那一批也单独写，理由同上：它和本机型是两次独立的请求。 */
    fun putWiderPlans(tag: String, plans: List<CommunityPlan>) {
        val previous = records[tag]
        records[tag] = AppDetailCacheEntry(
            votes = previous?.votes,
            mine = previous?.mine,
            comments = previous?.comments,
            fixes = previous?.fixes,
            at = previous?.at ?: 0L,
            votesAt = previous?.votesAt ?: 0L,
            commentsAt = previous?.commentsAt ?: 0L,
            plans = previous?.plans,
            plansAt = previous?.plansAt ?: 0L,
            widerPlans = plans,
            widerAt = currentTimeMillis(),
        )
        trim()
    }

    /** 没有记录时 `at` 是 0：那是「只记过方案」，四个查询仍然算没拉过。 */
    private fun isFresh(at: Long): Boolean = at > 0L && currentTimeMillis() - at < DETAIL_TTL_MILLIS

    /** 条数上限：挤掉「最后一次更新」最早的那一条，浏览过的一堆长尾包名不会一直占着内存。 */
    private fun trim() {
        while (records.size > MAX_ENTRIES) {
            val oldest = records.entries.minByOrNull {
                maxOf(it.value.at, it.value.plansAt, it.value.widerAt)
            } ?: return
            records.remove(oldest.key)
        }
    }
}

/**
 * One app's own page: what it is, whether this phone can live without it, and what other
 * owners of the same phone said about removing it.
 *
 * The vote is two-sided: people say either "the phone was fine without it" (green) or "removing
 * it broke something" (red), and the bar shows both sides at once. Votes are counted twice — on
 * this exact model and ROM version, and on every device — and the page lets the reader switch
 * between the two, because a verdict from a different ROM is context, not advice.
 *
 * The comments below the vote are the same thread a plan has: anybody can answer anybody, the
 * install can delete what it wrote, and a review written here is kept on the device as well, so it
 * is still readable when the backend cannot be reached.
 */
@Composable
fun AppDetailScreen(
    packageName: String,
    app: AppInfo?,
    profile: DeviceProfile?,
    notes: AppNoteStore,
    /** 本机收藏的应用包名；null 表示这一处不提供收藏按钮。 */
    savedApps: AppSavedStore? = null,
    /** 收藏内容的更新基线（新评论红点）：与收藏列表共用同一份。 */
    favoriteUpdates: FavoriteUpdateStore? = null,
    /** 收藏 / 取消收藏之后调一次：上层把收藏应用同步到服务端（邮件提醒用）。 */
    onSavedAppsChanged: () -> Unit = {},
    author: String,
    onOpenUrl: (String) -> Unit,
    /**
     * 点「推荐替换」那一行：目录里有这一条就在应用内打开它的详情页（`Screen.RecommendDetail`）。
     *
     * 返回 true 表示这一跳自己接住了；null / false 时照老样子把条目地址交给浏览器——调用点没接
     * 这条路由、或者目录里根本没有这一条时，点下去不能什么都不发生。
     */
    onOpenRecommendDetail: ((RecommendedApp) -> Boolean)? = null,
    onNavigateBack: () -> Unit,
    /** The community backend; null keeps the vote and the reviews local. */
    repository: PlanRepository? = null,
    /** Who the vote and the comments are recorded under: this install's identity number. */
    voter: String = "",
    /** This install's secret, needed to delete a comment it wrote. */
    token: String = "",
    /** Opens the page where this app's description can be corrected and voted on. */
    onOpenDescriptionFixes: (String) -> Unit = {},
    /**
     * 打开「这个包该标成什么级别」那一页：提案 + 投票，票够之后由工作流合并进名单仓库。
     *
     * 与 [onOpenDescriptionFixes] 分开两个入口：一个改说明、一个改徽标，门槛和生效方式都不同。
     */
    onOpenLevelFixes: (String) -> Unit = {},
    /**
     * 点评论头像：打开那个人的主页（`Screen.Uploader`）。空实现时头像不响应。
     */
    onOpenProfile: (String) -> Unit = {},
    /** Opens one of the plans that hold this app, from the related-plans drawer. */
    onOpenPlan: (Long) -> Unit = {},
    /**
     * The comment this page was opened on, from the inbox: its thread is put first and opened, so
     * "somebody answered you" lands on the answer rather than on the top of the page.
     */
    anchorCommentId: Long = 0L,
    /**
     * 聊天那一侧的仓储，只用于「把这个应用分享到某个会话」。
     *
     * null 表示这一页不提供分享——顶栏那个按钮会整颗不画，而不是点了以后报错。
     */
    social: SocialRepository? = null,
    /** 分享时署谁的名字；和 [voter] 是同一个身份，分开一个参数只是让调用点读起来更清楚。 */
    owner: String = "",
    onSendShare: suspend (ShareCard, Conversation) -> Boolean = { _, _ -> false },
    /** 分享面板里那颗「复制」动作：应用详情复制包名，交给上层写剪贴板并提示。 */
    onCopyShareLink: (String) -> Unit = {},
    /** 长按应用介绍时复制正文；由上层写剪贴板并提示。 */
    onCopyDescription: (String) -> Unit = {},
    /**
     * 直接在这一页卸载这个包；null 表示这个调用点没有接上卸载能力。
     *
     * 它不是另一套流程：确认框、设备规则、生物识别和结果提示都来自列表页那一套（同一个
     * view model），所以两处点的都是同一件事。
     */
    onUninstall: (() -> Unit)? = null,
    /** 已卸载的包直接装回去；null 与 [onUninstall] 同理。 */
    onReinstall: (() -> Unit)? = null,
    /**
     * 用 Root 把这个第三方应用写入系统挂载模块；null 表示当前平台/调用点不提供。
     * 应用不会卸载重装，重启后才会以系统应用方式挂载。
     */
    onSystemize: (suspend (String) -> SystemizeOutcome)? = null,
    /** 当前安装是否由 UniCanta 创建过系统化模块；用来在重启后显示撤销入口。 */
    isSystemized: Boolean = false,
    /** 删除 UniCanta 的系统化模块；应用数据不动，重启后恢复为普通用户应用。 */
    onRevertSystemize: (suspend (String) -> SystemizeOutcome)? = null,
    /** 系统模块写入或移除成功后安排重启。 */
    onRebootSystem: (suspend () -> SystemizeOutcome)? = null,
    /**
     * 名字与头像设过了没有——没设过这一页的评论发不出去（见 [IdentitySetup]）。
     *
     * 默认 [IdentitySetup.UNSET] 就是"没设过"：漏接的调用点宁可发不出去，也不给一条顶着 `#10000`
     * 的评论。上层传的是 `settingsViewModel.identitySetup`，改完名字当场就放开。
     */
    setupGate: IdentitySetup = IdentitySetup.UNSET,
    /**
     * 这台手机**没有**这个包时，用来画说明与级别的那条总库条目。
     *
     * 为什么需要它：方案详情里点一个包就进这一页，而方案常常带着别的机型才有的包
     * （比如 `com.qti.qcc` 这种高通平台组件）。那种包在本机扫不到，[app] 是 null，于是
     * 「这个包是什么」整段不画——用户看到的就是点进来一片空白。总库是按包名索引的，
     * 与这台机器装没装无关，所以拿它兜底：没有包，也还有“它是什么、能不能删”。
     */
    fallback: BloatData? = null,
    /**
     * 现在这条链实际在走的权限通道。这一页用它和 [profile] 的 ROM 一起判断「这个包能不能卸、
     * 能不能停用」（见 [capabilityOf]）——同一台机器换通道，结论不一样。
     */
    privilege: PrivilegeKind = PrivilegeKind.NONE,
) {
    val scope = rememberCoroutineScope()
    // 这个包上一次画出来的那一份（进程级，见 [ScreenCache]）：有它就先画它，网络回来的那一版再
    // 顶上去。这一页每次被导航进来都是新的 Composable 实例，`remember` 跟着一起没了，所以快照
    // 不能放在这里。
    val cacheKey = appDetailCacheKey(packageName, voter, token)
    // 单独一格按查看者隔离缓存评论列表（匿名单独一格）：换号首帧不会读到旧 liked/作者态。
    // ScreenCache 读盘同步发生在首帧前，断网重启时先显示上次成功拿到的评论。
    val commentsCacheKey = commentDiskCacheKeyFor(COMMENT_KIND_APP, packageName, voter, token)
    val cachedComments = remember(commentsCacheKey) {
        commentsCacheKey?.let { ScreenCache.get<List<PlanComment>>(it) }
    }
    // 没有后端时不用缓存：快照里存的都是社区内容，这一屏不会画它们。
    val cached = remember(cacheKey, repository) {
        if (repository == null || cacheKey == null) null else ScreenCache.get<AppDetailSnapshot>(cacheKey)
    }
    val initialComments = cachedComments?.takeIf { it.isNotEmpty() }
        ?: cached?.comments?.takeIf { it.isNotEmpty() }
        ?: emptyList()
    var reviews by remember { mutableStateOf<List<AppReview>>(emptyList()) }
    var comments by remember(packageName, voter) { mutableStateOf(initialComments) }
    var commentsRevision by remember(packageName, voter) { mutableIntStateOf(0) }
    var draft by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var submitFailed by remember { mutableStateOf(false) }
    // Whether the sticker panel under the bar is open; the page closes it when a tap lands outside.
    var pickerOpen by remember { mutableStateOf(false) }
    /** The comment being answered; null while the composer writes a new one. */
    var replyTo by remember { mutableStateOf<PlanComment?>(null) }
    var pendingDelete by remember { mutableStateOf<PlanComment?>(null) }
    // What this install said about the app, and what everybody else said. Both start from the cached
    // screen: the counts beside the buttons are the first thing that reads as "this page is loaded".
    var mine by remember(packageName) { mutableStateOf(cached?.mine) }
    // 这个应用有没有被本机收藏：星标按钮读它，收藏页「应用」栏读同一份 [AppSavedStore]。
    var appSaved by remember(packageName, savedApps) { mutableStateOf(savedApps?.isSaved(packageName) == true) }
    // 这个应用被多少账号收藏；读不到就保持 null，星标旁边不显示数字。
    var favoriteCount by remember(packageName, repository) { mutableStateOf<Int?>(null) }
    LaunchedEffect(packageName, repository) {
        favoriteCount = repository?.favoriteAppCount(packageName)
    }
    var votes by remember(packageName) { mutableStateOf(cached?.votes ?: PackageVotes.EMPTY) }
    var voting by remember { mutableStateOf(false) }
    /**
     * Which votes and comments the page shows: every device by default, because a thread narrowed to
     * one model is usually empty, and an empty thread reads as "nobody uses this" when the rest of
     * the world is one tap away. 0 is this model and ROM, 1 every device, 2 one system version.
     */
    var voteScope by remember(packageName) { mutableIntStateOf(1) }
    var systemsExpanded by remember(packageName) { mutableStateOf(false) }
    val selectedSystemState = remember(packageName) { mutableStateOf("") }
    val selectedSystem = selectedSystemState.value
    val onSystemChange: (String) -> Unit = { selectedSystemState.value = it }
    var recommendations by remember { mutableStateOf<Recommendations?>(null) }
    /**
     * The community's corrections of this app's description: the accepted one replaces the published
     * line, the rest are counted for the entry that opens their page.
     */
    var descriptionFixes by remember(packageName) { mutableStateOf(cached?.fixes.orEmpty()) }
    /**
     * 社区盖在这个包上的那枚章；null 或 [StampSummary.applied] 为空都表示"没盖"。
     *
     * 不并进 [AppDetailSnapshot]：那一份快照是四个查询一次写下来的，章是另一张表。它走进程内
     * 5 分钟缓存（见 StampCache），所以点开详情页一般不额外发请求。
     */
    var stamp by remember(packageName) { mutableStateOf<StampSummary?>(null) }
    var commentsLoading by remember(packageName, voter, repository) { mutableStateOf(false) }
    var commentsLoadFailed by remember(packageName, voter, repository) { mutableStateOf(false) }
    var commentsInitiallyLoaded by remember(packageName, voter, repository) { mutableStateOf(initialComments.isNotEmpty()) }
    var votesInitialLoad by remember(packageName, profile, repository) { mutableStateOf(false) }
    var voteLoadFailed by remember(packageName, profile, repository) { mutableStateOf(false) }
    var voteLoading by remember(packageName, profile, repository) { mutableStateOf(false) }
    // Why the last vote or comment did not go through, when the backend said something.
    var voteError by remember { mutableStateOf<String?>(null) }
    var sendError by remember { mutableStateOf<String?>(null) }
    /** 分享到聊天的会话选择开着没有。 */
    var sharing by remember { mutableStateOf(false) }
    /** Threads the reader opened with "展开 N 条回复"; the rest keep their answers folded. */
    var expandedThreads by remember { mutableStateOf(setOf<Long>()) }
    /** How many answers each open thread shows; absent means the first batch. */
    var shownReplies by remember { mutableStateOf(mapOf<Long, Int>()) }
    /**
     * Comments this install put away with the broken heart: a personal hide, this session only —
     * nothing on the server changes, and the page forgets it on the way out.
     */
    var hiddenComments by remember { mutableStateOf(setOf<Long>()) }
    /**
     * The plans of this phone that hold this app. The page answers "can this phone live without it";
     * the plans answer the other half — "who already proved a whole set that drops it", which is the
     * step a reader takes after one green vote. Loaded with the page so the drawer opens instantly.
     */
    var relatedPlans by remember(packageName) { mutableStateOf(cached?.relatedPlans.orEmpty()) }
    /**
     * 全社区里收了这个包的方案，不分机型。本机型那一批只有「同一台手机」的方案，对大多数人来说是空的；
     * 别人用老机型、别的 ROM 写的方案照样能抄（包名和顺序都在）。所以抽屉分两层：本机型在上，全社区在下。
     */
    var widerPlans by remember(packageName) { mutableStateOf(cached?.widerPlans.orEmpty()) }
    var widerLoading by remember(packageName) { mutableStateOf(false) }
    var relatedLoading by remember(packageName) { mutableStateOf(false) }
    /** Whether the related-plans drawer is out; it closes on the scrim, on the ×, and on a tap on a plan. */
    var drawerOpen by remember(packageName) { mutableStateOf(false) }

    /**
     * 把这一屏当前画着的东西写回进程缓存。
     *
     * 两个加载 effect 各管一半，所以不各存各的——那样谁后回来都会把另一半覆盖成过期的值。投票、
     * 发评论、删评论之后也走这里：否则下次进来先画出来的还是改动之前那一份，看着像回退。
     */
    fun saveToCache() {
        cacheKey?.let { key ->
            ScreenCache.put(
                key,
                AppDetailSnapshot(
                    votes = votes,
                    mine = mine,
                    comments = comments,
                    fixes = descriptionFixes,
                    relatedPlans = relatedPlans,
                    widerPlans = widerPlans,
                ),
            )
        }
        if (comments.isNotEmpty()) {
            // ScreenCache 持久化到本机；按查看者分格，冷启动后先画上次成功取得的评论，再让网络结果更新。
            commentsCacheKey?.let { ScreenCache.put(it, comments) }
        }
    }


    // 详情缓存的键。带机型与身份：这两样在首帧之后才异步到位，只按包名分份会让「空机型 + 空身份」
    // 那一趟的结果占住键位（见 [AppDetailCache.tag]）。每次重组按当前值重算，参数变了自然换键。
    //
    // 声明必须在下面的 LaunchedEffect 之前：Kotlin 的局部变量先声明后使用，而这个 composable
    // 里第一个用到它的 effect 在 415 行，原来把它写在 448 行，编译直接报未解析。
    val cacheTag = AppDetailCache.tag(packageName, profile, voter)

    // 与投票、描述修正并行启动；慢接口不再卡住评论区。
    LaunchedEffect(packageName, voter, repository, cacheTag) {
        val repo = repository ?: return@LaunchedEffect
        val revisionAtStart = commentsRevision
        val freshComments = AppDetailCache.freshComments(cacheTag)
        if (freshComments != null) {
            comments = freshComments
            commentsInitiallyLoaded = true
            commentsLoading = false
            commentsLoadFailed = false
            return@LaunchedEffect
        }

        commentsLoading = comments.isEmpty()
        commentsLoadFailed = false
        val result = repo.appCommentsResult(packageName, voter)
        if (revisionAtStart != commentsRevision) return@LaunchedEffect
        if (result.answered) {
            val merged = stableMerge(comments, result.comments) { it.id }
            if (merged !== comments) comments = merged
            commentsInitiallyLoaded = true
            commentsLoading = false
            commentsLoadFailed = false
            AppDetailCache.putComments(cacheTag, merged)
            if (merged.isEmpty()) {
                commentsCacheKey?.let(ScreenCache::remove)
            } else {
                commentsCacheKey?.let { ScreenCache.put(it, merged) }
            }
            saveToCache()
        } else if (comments.isEmpty()) {
            commentsLoading = false
            commentsLoadFailed = true
        }
    }

    LaunchedEffect(packageName, profile, repository) {
        val repo = repository ?: return@LaunchedEffect
        // 两批分开取：本机型（`plansFor`，按型号 + ROM + 版本匹配）与全社区（`plansForPackage`，
        // 不看机型）。本机型那批为空是常态——社区里同一台手机的方案很少——所以抽屉不能只画这一层，
        // 否则大多数人打开都看到「还没有这样的方案」，而这个包其实早被别的机型写进去过很多次。
        val warmPlans = AppDetailCache.freshPlans(cacheTag)
        val warmWider = AppDetailCache.freshWiderPlans(cacheTag)
        if (warmPlans != null && warmWider != null) {
            relatedPlans = warmPlans
            widerPlans = warmWider
            return@LaunchedEffect
        }
        // 有缓存就别点亮「正在读」：抽屉一打开先看到上一次的数字，刷新在背后发生。
        if (warmPlans == null && relatedPlans.isEmpty()) relatedLoading = true
        if (warmWider == null && widerPlans.isEmpty()) widerLoading = true
        if (warmPlans == null) {
            // The plans come back for this model and build only, which is the scope the first
            // section claims: a plan for another phone would put a set on screen that was never
            // proven here.
            val fresh = repo.plansFor(profile).filter { packageName in it.packages }
            // 失败时**不覆盖**：`plansFor` 拉挂了给的也是空列表，照着它画就等于因为一次断网把抽屉
            // 清空，而空抽屉写的是「本机型还没有这样的方案」——一句凭空的结论。
            if (repo.lastError == null && !repo.lastFailureWasNetwork) {
                relatedPlans = fresh
                AppDetailCache.putPlans(cacheTag, fresh)
            }
            relatedLoading = false
        }
        if (warmWider == null) {
            val wider = repo.plansForPackage(packageName)?.filter { it.id !in relatedPlans.map { p -> p.id } }
            // 同一套「失败不覆盖」：断网时保留上一次的名单，不画成「全社区都没有」。
            if (wider != null && repo.lastError == null && !repo.lastFailureWasNetwork) {
                widerPlans = wider
                AppDetailCache.putWiderPlans(cacheTag, wider)
            }
            widerLoading = false
        }
        saveToCache()
    }

    LaunchedEffect(packageName) {
        recommendations = Recommendations.load()
    }

    /** Where this page's unsent comment is kept; see [AppNoteStore.draftOf]. */
    val draftKey = "app:$packageName"

    // Half-typed text survives leaving the page: this is the page people leave to go and look
    // something up, which is exactly when a comment gets abandoned by accident.
    LaunchedEffect(draftKey) {
        notes.ensureReady()
        if (draft.isEmpty()) draft = notes.draftOf(draftKey)
    }
    LaunchedEffect(draft, draftKey) {
        notes.setDraft(draftKey, draft)
    }

    LaunchedEffect(packageName, voter, repository, cacheTag) {
        // 本机笔记每次都读：它在本地，很快，也跟后端无关，不算「旧数据」。
        reviews = notes.reviewsOf(packageName)
        val repo = repository
        voteLoadFailed = false
        if (repo == null) {
            commentsLoading = false
            commentsInitiallyLoaded = true
            votesInitialLoad = false
            voteLoading = false
            // 没有后端：这一页只剩本机自己的记录，缓存里那些社区内容在这一屏上不再成立。
            votes = PackageVotes.EMPTY
            mine = PackageVerdict.ofLocal(notes.packageVerdict(packageName))
            comments = emptyList()
            descriptionFixes = emptyList()
            return@LaunchedEffect
        }
        // 印章先取：命中进程内缓存时一个请求都不发，没命中才问一趟；问不到就保持"没盖"，
        // 不能因为这一枚章把整页拖成"没拉到"。它在 warm 分支**之前**，因为下面那条路会直接 return。
        stamp = LevelFixRepository(repo).stamps(packageName, voter) ?: stamp
        // 60 秒内拉过这一页就直接用那一份画，一个请求都不发——这是省掉那几万次调用的地方。
        val warm = AppDetailCache.freshDetail(cacheTag)
        if (warm != null) {
            votesInitialLoad = false
            voteLoading = false
            voteLoadFailed = false
            warm.votes?.let { votes = it }
            warm.fixes?.let { descriptionFixes = it }
            // 缓存里 `mine` 是 null 表示「还没投过」或者「上一次没问着后端」，两种都退回本机笔记，
            // 和下面拉取路径的兜底是同一句。
            mine = warm.mine ?: PackageVerdict.ofLocal(notes.packageVerdict(packageName))
            return@LaunchedEffect
        }
        // 四个查询各自记成败：`lastError` / `lastFailureWasNetwork` 每调一次就被重写，所以每次
        // 调完立刻读一遍。失败的那一块保留屏幕上原来那份（第一次进来时就是缓存），别的照常更新
        // ——一个查询挂了不该把整页换回空白。
        val cachedVotes = AppDetailCache.freshVotes(cacheTag)
        cachedVotes?.let { votes = it }
        votesInitialLoad = cachedVotes == null && warm?.votes == null && cached?.votes == null
        voteLoading = votesInitialLoad
        voteLoadFailed = false

        // 评论由独立 LaunchedEffect 同时启动，避免被投票统计、我的投票和描述修正串行挡住。
        val fetchedVotes = repo.packageVotes(packageName, profile)
        val votesOk = repo.lastError == null && !repo.lastFailureWasNetwork
        val backendVote = if (voter.isNotEmpty()) repo.myPackageVote(packageName, voter) else null
        val voteOk = repo.lastError == null && !repo.lastFailureWasNetwork
        val fetchedFixes = repo.descriptionFixes(packageName, voter)
        val fixesOk = repo.lastError == null && !repo.lastFailureWasNetwork

        if (votesOk && fetchedVotes != null) {
            votes = fetchedVotes
            votesInitialLoad = false
            voteLoading = false
            voteLoadFailed = false
        } else if (cachedVotes == null && votes == PackageVotes.EMPTY && cached?.votes == null) {
            voteLoadFailed = true
            voteLoading = false
        }
        if (fixesOk && fetchedFixes != null) descriptionFixes = fetchedFixes
        // The backend's copy of this install's vote wins over the local one: it is what the counts
        // next to it were computed from, and it survives a reinstall. 问不到的时候保留屏幕上那一份。
        if (voter.isEmpty() || voteOk) {
            mine = backendVote ?: PackageVerdict.ofLocal(notes.packageVerdict(packageName))
        }
        // 只写这一次真的拿到的组：失败的那一组留 null，缓存里上一次的值不动，和屏幕上留着旧的
        // 是同一件事；四组全挂时这次调用不会把时间戳往前推，下次打开照旧重试。
        AppDetailCache.putDetail(
            tag = cacheTag,
            votes = fetchedVotes.takeIf { votesOk },
            mine = mine,
            mineLoaded = voter.isEmpty() || voteOk,
            fixes = fetchedFixes.takeIf { fixesOk },
        )
        saveToCache()
    }

    /**
     * 本机笔记只有两态：能删 / 不能删。「不知道」在这份笔记里的意思是"没有结论"，
     * 所以是删掉那一条，而不是塞一个假值——后端不通时页面拿它兜底，兜出来的应当是"没表态"，
     * 不是我替自己编出来的一个判断。
     */
    suspend fun rememberVerdict(verdict: PackageVerdict) {
        when (verdict) {
            PackageVerdict.CAN_REMOVE -> notes.setPackageVerdict(packageName, true)
            PackageVerdict.CANNOT_REMOVE -> notes.setPackageVerdict(packageName, false)
            PackageVerdict.UNKNOWN -> notes.clearPackageVerdict(packageName)
        }
    }

    // 下面这些提示在协程 / 回调里赋值，那里读不了 stringResource，先在这里取好。
    val txtVoteFailed = stringResource(Res.string.app_vote_failed)
    val txtVoteFailedHint = stringResource(Res.string.app_vote_failed_hint)
    val txtSendFailed = stringResource(Res.string.plan_send_failed)
    val txtSendFailedHint = stringResource(Res.string.plan_send_failed_hint)
    val txtLibraryAdded = stringResource(Res.string.app_library_added)
    val txtNoIdentity = stringResource(Res.string.app_no_identity)
    val txtAgreed = stringResource(Res.string.app_agreed)
    val txtDisagreed = stringResource(Res.string.app_disagreed)
    val txtLevelFailed = stringResource(Res.string.app_level_failed)
    val castVote: (PackageVerdict) -> Unit = { verdict ->
        if (!voting) {
            scope.launch {
                voting = true
                voteError = null
                val fresh = repository?.votePackage(packageName, voter, verdict, profile)
                if (fresh == null) {
                    // Nothing was recorded: keep the page showing what the server still says.
                    voteError = repository?.lastError?.let { txtVoteFailed.replace("%1\$s", it) } ?: txtVoteFailedHint
                    if (repository == null) {
                        // No backend configured: the vote is this phone's own note, as before.
                        mine = verdict
                        rememberVerdict(verdict)
                    }
                } else {
                    mine = verdict
                    votes = fresh
                    rememberVerdict(verdict)
                    // 票数变了，缓存也跟着变：否则下次进来先画出来的是投之前那个数。
                    saveToCache()
                    // 顺手打破 TTL：投票返回的就是新鲜计数，没有理由再等 60 秒才看到自己那一票。
                    AppDetailCache.putDetail(
                        tag = cacheTag,
                        votes = fresh,
                        mine = verdict,
                        mineLoaded = true,
                    )
                }
                voting = false
            }
        }
    }

    val send: () -> Unit = {
        val body = draft.trim()
        // 名字/头像没设完：连本地那份也不写——写了就是一条谁都没收到的"我的评论"。
        if (!setupGate.ready) {
            sendError = setupGate.refusal
            submitFailed = true
        } else if (body.isNotEmpty() && !sending) {
            val signature = author.ifEmpty { "u-anon" }
            scope.launch {
                sending = true
                // The device copy first: a review written offline is still this install's, and it
                // is what the page falls back to while the community thread is out of reach.
                notes.addReview(
                    packageName,
                    AppReview(
                        author = signature,
                        body = body,
                        model = profile?.displayModel.orEmpty(),
                        sdk = profile?.sdk ?: 0,
                        createdAt = "",
                        removable = mine == PackageVerdict.CAN_REMOVE,
                        system = profile?.systemLabel().orEmpty(),
                    ),
                )
                reviews = notes.reviewsOf(packageName)
                val posted = repository?.commentOnApp(
                    pkg = packageName,
                    body = body,
                    author = signature,
                    authorId = voter,
                    replyTo = replyTo?.id ?: 0L,
                    deviceModel = profile?.displayModel.orEmpty(),
                    systemName = profile?.systemLabel().orEmpty(),
                    replyToName = replyTo?.author.orEmpty(),
                )
                submitFailed = repository != null && posted == null
                if (submitFailed) {
                    // "网络问题" is wrong half the time: the backend names the actual refusal.
                    sendError = repository?.lastError?.let { txtSendFailed.replace("%1\$s", it) } ?: txtSendFailedHint
                } else {
                    sendError = null
                    draft = ""
                    replyTo = null
                    commentsRevision++
                    val revisionAtStart = commentsRevision
                    // 重新拉一遍线程；拉不到就留着刚才那份，别把已经读到的评论清空。
                    repository?.let { repo ->
                        val latest = repo.appComments(packageName, voter)
                        if (revisionAtStart == commentsRevision &&
                            repo.lastError == null && !repo.lastFailureWasNetwork
                        ) {
                            comments = latest
                            commentsInitiallyLoaded = true
                            // 刚发出去那条要能马上再看见：缓存里的评论列表比这一份旧，写回去。
                            AppDetailCache.putComments(cacheTag, latest)
                        }
                    }
                    saveToCache()
                }
                sending = false
            }
        }
    }

    val likeComment: (PlanComment) -> Unit = { comment ->
        if (comment.id > 0L) {
            val wanted = !comment.liked
            // The page answers the tap at once; the backend's count corrects it when it answers.
            commentsRevision++
            val revisionAtStart = commentsRevision
            comments = comments.updatedComment(comment.id) {
                it.copy(liked = wanted, likes = (it.likes + if (wanted) 1 else -1).coerceAtLeast(0))
            }
            scope.launch {
                val result = repository?.likeComment(comment.id, voter, wanted)
                if (result != null && revisionAtStart == commentsRevision) {
                    comments = comments.updatedComment(comment.id) {
                        it.copy(liked = result.liked, likes = result.likes)
                    }
                    // 心形和计数都落到缓存里，切回来不会先画成没点过的样子。
                    saveToCache()
                    AppDetailCache.putComments(cacheTag, comments)
                }
            }
        }
    }

    // ---- 本机有、总库里没有的包：上报 + 认同/不认同
    //
    // 只在「本机装着（app != null）而总库没有条目（fallback == null）」时出现：那正是名单缺一条
    // 的情况 —— 他手里有这个包，别处查不到它是什么。这一页本来就会为这个包发几个请求，所以这里
    // 只多问一次，而且只在这种缺条目的包上问；库里已经有条目的包一个字都不发。
    val additionsRepo = remember(repository) { repository?.let { PackageAdditionsRepository(it) } }
    var addition by remember(packageName) { mutableStateOf<PackageAddition?>(null) }
    var additionChecked by remember(packageName) { mutableStateOf(false) }
    var libraryBusy by remember { mutableStateOf(false) }
    var libraryNotice by remember(packageName) { mutableStateOf<String?>(null) }
    var additionFormOpen by remember { mutableStateOf(false) }
    var additionSubmitting by remember { mutableStateOf(false) }
    var additionFormError by remember { mutableStateOf<String?>(null) }
    val missingFromLibrary = app != null && fallback == null && additionsRepo != null

    LaunchedEffect(packageName, additionsRepo, app, fallback) {
        val repo = additionsRepo ?: return@LaunchedEffect
        // 要问的两种情况：本机装着但总库缺一条（上报卡），或本机没装、总库/上报里却没有名字。
        val wantsAddition = (app != null && fallback == null) ||
            (app == null && fallback?.name.isNullOrBlank())
        if (!wantsAddition) {
            addition = null
            return@LaunchedEffect
        }
        if (additionChecked) return@LaunchedEffect
        additionChecked = true
        addition = repo.state(packageName, voter)
    }

    // 本机装了这个包就用系统给的标签；没装（从聊天/方案里点包名进来）就用总库/社区上报里
    // 填的名字（如「漩涡」）。两处都没有才退回包名——页面上总得有个东西能当标题。
    val displayName = app?.name?.takeIf { it.isNotBlank() }
        ?: fallback?.name?.takeIf { it.isNotBlank() }
        ?: addition?.name?.takeIf { it.isNotBlank() }
        ?: packageName

    val submitAddition: (String, String, String, String) -> Unit = { pkg, name, removal, notes ->
        val repo = additionsRepo
        if (repo != null) {
            additionSubmitting = true
            additionFormError = null
            scope.launch {
                // 表单里存的是枚举名，后端与名单要的是 `Recommended` 这套写法。
                val result = repo.report(
                    pkg = pkg,
                    name = name,
                    removal = AppBadgeInfo.entries.firstOrNull { it.name == removal }?.listName ?: removal,
                    notes = notes,
                    device = profile?.shortLabel().orEmpty(),
                    author = author,
                    authorId = voter,
                )
                when (result) {
                    is LevelFixResult.Ok -> {
                        addition = result.value
                        additionFormOpen = false
                        libraryNotice = txtLibraryAdded
                    }
                    is LevelFixResult.Failed -> additionFormError = result.reason
                }
                additionSubmitting = false
            }
        }
    }

    val voteAddition: (Boolean) -> Unit = { agree ->
        val repo = additionsRepo
        val current = addition
        if (voter.isEmpty()) {
            libraryNotice = txtNoIdentity
        } else if (repo != null && current != null) {
            libraryBusy = true
            scope.launch {
                when (val result = repo.vote(current.id, voter, agree)) {
                    is LevelFixResult.Ok -> {
                        addition = result.value
                        libraryNotice = if (agree) txtAgreed else txtDisagreed
                    }
                    is LevelFixResult.Failed -> libraryNotice = txtLevelFailed.replace("%1\$s", result.reason)
                }
                libraryBusy = false
            }
        }
    }

    if (additionFormOpen) {
        PackageReportDialog(
            initialPackage = packageName,
            deviceLabel = profile?.shortLabel().orEmpty(),
            // 本机装着它：名字与档位从这一行带过去，人只需要补一句"它是什么"。
            initialName = app?.name.orEmpty(),
            initialRemoval = app?.badgeInfo?.name,
            submitting = additionSubmitting,
            error = additionFormError,
            onDismiss = {
                if (!additionSubmitting) {
                    additionFormOpen = false
                    additionFormError = null
                }
            },
            onSubmit = submitAddition,
        )
    }

    pendingDelete?.let { comment ->
        CantaDialog(
            onDismissRequest = { pendingDelete = null },
            title = stringResource(Res.string.app_delete_comment),
            buttons = {
                TextButton(onClick = { pendingDelete = null }) { Text(stringResource(Res.string.cancel)) }
                TextButton(onClick = {
                    pendingDelete = null
                    scope.launch {
                        repository?.deleteComment(comment.id, voter, token)
                        commentsRevision++
                        val revisionAtStart = commentsRevision
                        // 删完重拉；拉不到就保留原样，缓存也不动——屏幕上的东西没变，缓存不该变。
                        repository?.let { repo ->
                            val latest = repo.appComments(packageName, voter)
                            if (revisionAtStart == commentsRevision &&
                                repo.lastError == null && !repo.lastFailureWasNetwork
                            ) {
                                comments = latest
                                commentsInitiallyLoaded = true
                                // 删掉的那一条不能靠缓存又冒出来，这一份比缓存里的新。
                                AppDetailCache.putComments(cacheTag, latest)
                                saveToCache()
                            }
                        }
                    }
                }) {
                    Text(stringResource(Res.string.delete), color = MaterialTheme.colorScheme.error)
                }
            },
        ) {
            Text(
                text = stringResource(Res.string.app_delete_comment_body, comment.body.take(40)),
                fontSize = 12.sp,
            )
        }
    }

    // 这一页正开着：把当前评论数记进收藏更新基线，同时算「看过」——从红点引导点进来后，
    // 这一条的红点要熄灭。只在评论已经读到（或缓存里有）时才记，加载失败时不能当成 0 条。
    LaunchedEffect(packageName, commentsInitiallyLoaded, comments.size, appSaved) {
        if (!commentsInitiallyLoaded || appSaved != true) return@LaunchedEffect
        val updates = favoriteUpdates ?: return@LaunchedEffect
        updates.see(FavoriteKind.APP, packageName, appFavoriteVersion(comments.size))
    }

    Scaffold(
        // The title bar floats over the content as a transparent layer, like the plan page: what
        // scrolls up under it stays readable through it, and the page's first card starts just
        // under the status bar.
        bottomBar = {
            CommentComposer(
                draft = draft,
                onDraftChange = {
                    draft = it
                    if (submitFailed) submitFailed = false
                },
                onSend = send,
                replyToName = replyTo?.author.orEmpty(),
                onCancelReply = { replyTo = null },
                sending = sending,
                failed = submitFailed,
                failLabel = sendError ?: txtSendFailedHint,
                pickerOpen = pickerOpen,
                onPickerOpenChange = { pickerOpen = it },
                gateHint = setupGate.prompt,
            )
        },
    ) { padding ->
        // The thread follows the same device scope as the vote above it: with "只看本机" picked, a
        // Redmi K70 page lists what K70 owners wrote, not what a Redmi K30 Ultra wrote.
        val visibleComments = remember(comments, voteScope, selectedSystem, profile?.displayModel) {
            scopedToDevice(comments, voteScope, selectedSystem, profile?.displayModel.orEmpty())
        }
        val threads = remember(visibleComments, anchorCommentId) {
            visibleComments.threads().withAnchorFirst(anchorCommentId)
        }
        // The thread the reader came for is opened, not folded: an answer reached from the inbox is
        // behind "展开 N 条回复", and having to open it again means the tap did not really take them
        // there.
        //
        // [visibleComments] is part of the key on purpose: on the first frame the comments have not
        // arrived yet, so an effect keyed on the anchor alone never finds the row and leaves the
        // thread folded.
        //
        // 找到那一条之后才滚：锚点是一条已经被删掉的旧评论时，`threadOf` 给 null，这时滚到评论区
        // 只会让人落到一段跟他无关的评论里，停在页顶反而更诚实。
        var anchorOpened by remember(anchorCommentId) { mutableStateOf(false) }
        // 评论那一段的落点：头一张卡是 hero，「评论 · N」那一行接着它。
        val commentListState = rememberLazyListState()
        // 闪光：哪一行（[flashId]）该亮，亮度从 [flash] 里读。0L 表示没有行在亮。
        var flashId by remember { mutableStateOf(0L) }
        val flash = remember { Animatable(0f) }
        LaunchedEffect(anchorCommentId, threads) {
            if (anchorCommentId <= 0L || anchorOpened) return@LaunchedEffect
            val anchored = threads.threadOf(anchorCommentId) ?: return@LaunchedEffect
            anchorOpened = true
            expandedThreads = expandedThreads + anchored.comment.id
            // 点一条评论进来，落点是评论那一段，不是这页的顶上：应用页的头几张卡（描述、投票、
            // 修正）加起来比一屏还长，只把线程排到最前而不滚过去，人还是要自己滑半天才看见自己那条。
            //
            // 目标是锚点那一行本身，不是「评论 · N」那一行：`withAnchorFirst` 把线程排到第一，
            // 所以是评论段头下面一行；段头和线程之间还可能有那行「只看本机：另有 N 条…」。
            val scopedGap = if (visibleComments.size < comments.size) 1 else 0
            val targetIndex = COMMENT_SECTION_INDEX + 1 + scopedGap
            commentListState.scrollToItem(targetIndex)
            // 再补一段 scrollBy 把这一行挪到竖直中间：负偏移的 scrollToItem 会被量测夹回 0。
            val layout = commentListState.layoutInfo
            val row = layout.visibleItemsInfo.firstOrNull { it.index == targetIndex }
            val viewport = layout.viewportSize.height
            if (row != null && viewport > 0) {
                val delta = (row.offset + row.size / 2f) - viewport / 2f
                if (kotlin.math.abs(delta) > 1f) commentListState.scrollBy(delta)
            }
            flashId = anchorCommentId
        }
        // 闪光单独一个 effect，只跟 [flashId] 走：上面那个 effect 找的是线程，两件事互不牵连。
        LaunchedEffect(flashId) {
            if (flashId == 0L) return@LaunchedEffect
            repeat(2) {
                flash.animateTo(0.9f, tween(170))
                flash.animateTo(0f, tween(240))
            }
            flashId = 0L
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = padding.calculateBottomPadding())
                // 点页面空白：不只收表情面板，连输入框的焦点和输入法一起收掉（见 dismissInputOnTap）。
                .dismissInputOnTap { pickerOpen = false },
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                state = commentListState,
                // The slim bar's height is exactly the content's top edge: no gap of its own.
                contentPadding = PaddingValues(
                    top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + FlTopBarCompactHeight - 8.dp,
                    bottom = 16.dp,
                ),
            ) {
            item {
                AppHero(
                    app = app,
                    packageName = packageName,
                    recommendations = recommendations,
                    // 目录里有这一条 → 进我们自己的条目页（图标、介绍、下载安装、评论都在那儿）；
                    // 没有或接不住 → 保持老做法，直接开浏览器。
                    onOpenRecommendation = { app ->
                        if (onOpenRecommendDetail?.invoke(app) != true) onOpenUrl(app.url)
                    },
                    selectedSystem = selectedSystem,
                    onSystemChange = onSystemChange,
                    systemsExpanded = systemsExpanded,
                    onSystemsExpandedChange = { systemsExpanded = it },
                    votes = votes,
                    voteInitialLoad = votesInitialLoad,
                    voteLoadFailed = voteLoadFailed,
                    scope = voteScope,
                    onScopeChange = { voteScope = it },
                    profile = profile,
                    mine = mine,
                    voting = voting,
                    voteError = voteError,
                    onVote = castVote,
                    fixes = descriptionFixes,
                    comments = visibleComments,
                    commentsLoading = commentsLoading,
                    commentsLoadFailed = commentsLoadFailed,
                    onCopyDescription = onCopyDescription,
                    onOpenDescriptionFixes = { onOpenDescriptionFixes(packageName) },
                    onOpenLevelFixes = { onOpenLevelFixes(packageName) },
                    onUninstall = onUninstall,
                    onReinstall = onReinstall,
                    onSystemize = onSystemize,
                    isSystemized = isSystemized,
                    onRevertSystemize = onRevertSystemize,
                    onRebootSystem = onRebootSystem,
                    // 社区盖在这个包上的章（票够了才有）；没盖这一块整块不画。
                    stamp = stamp,
                    // 本机没有这个包（方案里带着别的机型的包）时，说明与级别从总库那条取。
                    fallback = fallback,
                    // 「这台机器能不能卸 / 能不能停用」要通道：同一台机器换通道，结论不一样。
                    privilege = privilege,
                    fallbackName = displayName,
                )
            }
            // 本机有、库里没有：名单缺一条，让看见这个包的人把它补进来（见 PackageLibraryCard）。
            if (missingFromLibrary) {
                item {
                    PackageLibraryCard(
                        packageName = packageName,
                        addition = addition,
                        busy = libraryBusy,
                        notice = libraryNotice,
                        onReport = {
                            additionFormError = null
                            additionFormOpen = true
                        },
                        onVote = voteAddition,
                    )
                }
            }
            // 段头和提示合成同一个 item：下面「点评论进来滚到那一行」是按下标算的
            // （`COMMENT_SECTION_INDEX + 1`），提示另起一行会把那条公式推后一格。
            item {
                Column {
                    SectionHeading(stringResource(Res.string.app_comments_heading, visibleComments.size))
                    // 一句话就够：评论区最容易坑人的是「可以删」三个字不要成本，票才是别人真按过的。
                    // 原来那版把红绿标记的含义也写在这里，两行小字把评论区往下推了一截，删掉；
                    // 标记本身的含义在长按菜单的说明里。
                    Text(
                        text = stringResource(Res.string.app_comments_note),
                        style = FlText.caption2,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 4.dp),
                    )
                }
            }
            // The count above is the scoped one; say what it left out, so a short thread does not
            // read as "nobody else wrote anything" when the rest is one tap away.
            if (visibleComments.size < comments.size) {
                item {
                    Text(
                        text = stringResource(Res.string.app_other_models, comments.size - visibleComments.size),
                        style = FlText.caption2,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                    )
                }
            }
            when {
                threads.isNotEmpty() -> commentThreads(
                    threads = threads,
                    me = author,
                    // 评论线程自己那一格缓存：这一页有页面级快照，但评论是它单独一批拉回来的，
                    // 换了机型/视野重进时先垫上一次那批，省一次空白；按查看者隔离，避免换号串 liked。
                    cacheKind = COMMENT_KIND_APP,
                    cacheTarget = packageName,
                    cacheViewer = voter,
                    cacheToken = token,
                    expanded = expandedThreads,
                    shownReplies = shownReplies,
                    onShowMoreReplies = { key ->
                        shownReplies = shownReplies + (key to ((shownReplies[key] ?: FIRST_REPLY_BATCH) + NEXT_REPLY_BATCH))
                    },
                    onToggleThread = { key ->
                        if (key in expandedThreads) shownReplies = shownReplies - key
                        expandedThreads =
                            if (key in expandedThreads) expandedThreads - key else expandedThreads + key
                    },
                    onReply = { comment ->
                        replyTo = comment
                        submitFailed = false
                    },
                    onDelete = { comment -> pendingDelete = comment },
                    onLike = likeComment,
                    hidden = hiddenComments,
                    onHide = { key ->
                        hiddenComments = if (key in hiddenComments) hiddenComments - key else hiddenComments + key
                    },
                    highlightId = flashId,
                    highlight = flash.value,
                    // 点头像＝看那个人的主页：评论里说的机型、他写过的其它方案都在那边。
                    onOpenProfile = { comment ->
                        val owner = comment.authorId.ifBlank {
                            comment.author.trim().removePrefix("#")
                                .takeIf { it.isNotEmpty() && it.all(Char::isDigit) }
                                .orEmpty()
                        }
                        if (owner.isNotEmpty()) onOpenProfile(owner)
                    },
                )

                // Nothing from the community: what this install wrote itself is still worth
                // showing, and it is all there is until the thread loads again.
                reviews.isNotEmpty() -> {
                    item {
                        Text(
                            text = stringResource(Res.string.app_comments_yours),
                            style = FlText.caption2,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        )
                    }
                    items(reviews) { review -> ReviewRow(review) }
                }

                visibleComments.isEmpty() && commentsLoading -> item {
                    Text(
                        text = stringResource(Res.string.app_comments_loading_inline),
                        style = FlText.caption2,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
                visibleComments.isEmpty() && commentsLoadFailed -> item {
                    Text(
                        text = stringResource(Res.string.app_comments_load_failed),
                        style = FlText.footnote,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
                visibleComments.isEmpty() && !commentsInitiallyLoaded -> item {
                    Text(
                        text = stringResource(Res.string.app_comments_loading_inline),
                        style = FlText.caption2,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
                else -> item {
                    Text(
                        text = stringResource(Res.string.app_comments_empty),
                        style = FlText.footnote,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
            }
            // The floating title bar, drawn last so it sits over the scroll.
            ScreenTopBar(
                title = displayName,
                onNavigateBack = onNavigateBack,
                height = FlTopBarCompactHeight,
                actions = {
                    // 收藏 / 取消收藏这个应用：收藏后出现在「我的 → 收藏 → 应用」栏里，
                    // 有新评论时靠收藏更新红点引导回来。
                    if (savedApps != null) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(percent = 50))
                                .clickable {
                                    val nowSaved = savedApps.toggleSaved(packageName)
                                    appSaved = nowSaved
                                    favoriteCount = favoriteCount?.let {
                                        (it + if (nowSaved) 1 else -1).coerceAtLeast(0)
                                    }
                                    if (!nowSaved) {
                                        favoriteUpdates?.forget(FavoriteKind.APP, packageName)
                                    } else if (commentsInitiallyLoaded) {
                                        favoriteUpdates?.observe(
                                            FavoriteKind.APP,
                                            packageName,
                                            appFavoriteVersion(comments.size),
                                        )
                                    }
                                    onSavedAppsChanged()
                                }
                                .padding(horizontal = 9.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = if (appSaved) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                contentDescription = stringResource(
                                    if (appSaved) Res.string.app_unsave_a11y else Res.string.app_save_a11y,
                                ),
                                modifier = Modifier.size(18.dp),
                                tint = if (appSaved) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            )
                            favoriteCount?.takeIf { it > 0 }?.let { count ->
                                Spacer(Modifier.width(3.dp))
                                Text(
                                    text = "$count",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                    // The glyph plus the count: the number is the reason to open the drawer, and a
                    // bare icon would leave "are there even any plans with this app?" unanswered
                    // until after the tap.
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(percent = 50))
                            .clickable { drawerOpen = true }
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlaylistAddCheck,
                            contentDescription = stringResource(Res.string.app_in_plans_a11y),
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                        val planTotal = relatedPlans.size + widerPlans.size
                        if (planTotal > 0) {
                            Spacer(Modifier.width(3.dp))
                            Text(
                                text = "$planTotal",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                    if (social != null) {
                        IconButton(onClick = { sharing = true }) {
                            Icon(
                                imageVector = Icons.Default.Share,
                                contentDescription = stringResource(Res.string.app_share_a11y),
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                },
            )
            // The drawer: a scrim that fades and a panel that slides in from the right, both drawn
            // over the bar — a surface opened by the bar should be able to cover it.
            AnimatedVisibility(
                visible = drawerOpen,
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.32f))
                        .clickable { drawerOpen = false },
                )
            }
            AnimatedVisibility(
                visible = drawerOpen,
                enter = slideInHorizontally(initialOffsetX = { it }),
                exit = slideOutHorizontally(targetOffsetX = { it }),
                modifier = Modifier.align(Alignment.CenterEnd),
            ) {
                RelatedPlansPanel(
                    plans = relatedPlans,
                    widerPlans = widerPlans,
                    loading = relatedLoading,
                    widerLoading = widerLoading,
                    onOpenPlan = { id ->
                        drawerOpen = false
                        onOpenPlan(id)
                    },
                    onClose = { drawerOpen = false },
                )
            }
        }
    }
    // 抖音式底部分享面板：第一排复制 + 发送到会话，第二排占位渠道。
    if (sharing) {
        val title = displayName
        val androidAppNote = stringResource(Res.string.app_android_app)
        ShareSheet(
            onDismiss = { sharing = false },
            copyLabel = stringResource(Res.string.app_copy_package),
            onCopy = { onCopyShareLink(packageName) },
            repository = social,
            owner = owner,
            doneHint = stringResource(Res.string.app_shared),
            onSend = { target ->
                onSendShare(
                    ShareCard(
                        kind = "app",
                        target = packageName,
                        title = title,
                        note = buildString {
                            append(androidAppNote)
                            if (!app?.versionName.isNullOrBlank()) append(" · ").append(app?.versionName)
                        },
                    ),
                    target,
                )
            },
            // 底部那排占位渠道：先摆出来，功能后面接。
            extraChannels = listOf(
                ShareSheetChannel("link", stringResource(Res.string.app_share_link), Icons.Default.Link),
                ShareSheetChannel("more", stringResource(Res.string.common_more), Icons.Default.MoreHoriz),
            ),
        )
    }
}

/** The app itself: icon, name, package, version, size, and the two-sided vote about removing it. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun AppHero(
    app: AppInfo?,
    packageName: String,
    recommendations: Recommendations?,
    onOpenRecommendation: (RecommendedApp) -> Unit,
    selectedSystem: String,
    onSystemChange: (String) -> Unit,
    systemsExpanded: Boolean,
    onSystemsExpandedChange: (Boolean) -> Unit,
    votes: PackageVotes,
    scope: Int,
    onScopeChange: (Int) -> Unit,
    profile: DeviceProfile?,
    mine: PackageVerdict?,
    voting: Boolean,
    voteError: String? = null,
    voteInitialLoad: Boolean,
    voteLoadFailed: Boolean,
    onVote: (PackageVerdict) -> Unit,
    /** The community's corrections of this app's description; empty when nobody filed one. */
    fixes: List<DescriptionFix> = emptyList(),
    comments: List<PlanComment>,
    commentsLoading: Boolean = false,
    commentsLoadFailed: Boolean = false,
    onCopyDescription: (String) -> Unit = {},
    onOpenDescriptionFixes: () -> Unit = {},
    /** 打开「级别修正」那一页；这一页自己不发请求，只在点开时联网。 */
    onOpenLevelFixes: () -> Unit = {},
    /** 卸载这个包；null 表示这一页不提供这个动作。 */
    onUninstall: (() -> Unit)? = null,
    /** 把已卸载的包装回去；null 与 [onUninstall] 同理。 */
    onReinstall: (() -> Unit)? = null,
    onSystemize: (suspend (String) -> SystemizeOutcome)? = null,
    isSystemized: Boolean = false,
    onRevertSystemize: (suspend (String) -> SystemizeOutcome)? = null,
    onRebootSystem: (suspend () -> SystemizeOutcome)? = null,
    /** 社区盖在这个包上的章；[StampSummary.applied] 为空表示没盖，这一块整块不画。 */
    stamp: StampSummary? = null,
    /** 本机没有这个包时，总库里那一条（说明与级别都从它取）。 */
    fallback: BloatData? = null,
    /** 本机没装这个包时显示的名字（总库/社区上报里填的，如「漩涡」）；空则退回包名。 */
    fallbackName: String = "",
    /** 这条链在走的通道：与 [profile] 的 ROM 一起决定「能不能卸 / 能不能停用」。 */
    privilege: PrivilegeKind = PrivilegeKind.NONE,
) {
    val scheme = MaterialTheme.colorScheme
    val recommended = remember(recommendations, packageName) {
        recommendations?.apps?.firstOrNull { packageName in it.replacesPackages }
    }
    val appliedFix = remember(fixes) { fixes.firstOrNull { it.applied } }
    val uninstalled = app?.isUninstalled == true
    // 本机扫不到这个包，但总库认识它：级别与说明照样画出来，别让人点进来只看到一行包名。
    val badge = app?.badgeInfo ?: fallback?.badgeInfo
    /** 徽标那一段的完整说明正开着没有；null 表示没开，值是开的那一档。点哪枚标签都开这一张。 */
    var badgeSheet by remember { mutableStateOf<AppBadgeInfo?>(null) }
    /** 轮播里被点开看全文的那一页。 */
    var expandedPage by remember { mutableStateOf<DescriptionPage?>(null) }
    Column(modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // 图标和它的状态一起：那个「未卸载 / 已卸载」的胶囊就贴在图标底下，说明的是这颗
            // 图标本身；右侧那块位置留给真正能做的事——卸载，或者把它装回去。
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (app != null) {
                    AppIconImage(app, size = 56.dp)
                } else {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(scheme.surfaceContainerHighest),
                    )
                }
                if (app != null) {
                    Spacer(Modifier.height(5.dp))
                    UninstallStatus(app)
                    // 「在不在」说完了还要说「开没开着」：停用/暂停的包照样在这台手机里，只看
                    // 那一枚「未卸载」会让人以为它正常开着。只在停着的时候多画这一枚，撤掉的
                    // 包不画——那时说什么停用都没有意义。
                    if (!app.isUninstalled && (app.isDisabled || app.isSuspended)) {
                        Spacer(Modifier.height(4.dp))
                        DisabledStatus()
                    }
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = app?.name ?: fallbackName.ifBlank { packageName },
                    style = FlText.title3,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = packageName,
                    style = FlText.caption2.copy(fontFamily = FontFamily.Monospace),
                    // 卸载完了就划掉：包名上一条和状态同一个颜色的横杠，一眼能看出这一页说的是
                    // 一个这台手机上已经没有了的包。
                    color = if (uninstalled) CANNOT_REMOVE else scheme.onSurfaceVariant,
                    textDecoration = if (uninstalled) TextDecoration.LineThrough else null,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val facts = buildList {
                    app?.let { add("v${it.versionName}") }
                    app?.apkSize?.let { add(formatSize(it)) }
                    if (app?.isSystemApp == true) add(stringResource(Res.string.app_system_app))
                }
                if (facts.isNotEmpty()) {
                    Text(
                        text = facts.joinToString(" · "),
                        style = FlText.caption1,
                        color = scheme.onSurfaceVariant,
                    )
                }
                // 这台机器拿这个包有没有办法：能卸、能停用，还是注定被拒。写在版本号那一行下面
                // 而不是塞进那一行——两条信息说的不是一件事，而且这里要能带上原因。
                app?.let { info ->
                    CapabilityLine(capabilityOf(info, profile?.rom.orEmpty(), privilege))
                }
            }
            if (app != null) {
                Spacer(Modifier.width(8.dp))
                UninstallAction(
                    uninstalled = uninstalled,
                    onUninstall = onUninstall,
                    onReinstall = onReinstall,
                )
            }
        }

        if (app != null && !app.isUninstalled && onSystemize != null) {
            Spacer(Modifier.height(8.dp))
            SystemizeAppAction(
                packageName = app.packageName,
                appName = app.name,
                appIsSystem = app.isSystemApp,
                initiallySystemized = isSystemized,
                onSystemize = onSystemize,
                onRevertSystemize = onRevertSystemize,
                onRebootSystem = onRebootSystem,
            )
        }

        // What can stand in for this app, as a card of its own: the tile, the name, and a plain
        // "推荐替换" that says what tapping it does. It used to be a bare arrow of text.
        recommended?.let { suggestion ->
            Spacer(Modifier.height(10.dp))
            ReplacementRow(suggestion = suggestion, onOpen = { onOpenRecommendation(suggestion) })
        }

        // 一档只留一枚彩色标签：这一档的定义和「删了会怎样」都不摆了，点开才看。头部原来被
        // 两段解释文字占掉，投票和评论被挤到下面去。
        //
        // 点哪一枚就看哪一枚：档位徽标 → 这一档的定义与「删了会怎样」，两枚后果标记 → 各自那句。
        // 原来整排是一颗"点开看说明 ›"的按钮，说的是同一件事、还得先找那句话再点。
        badge?.let { shown ->
            Spacer(Modifier.height(8.dp))
            // 档位徽标和两枚后果标记（会破坏功能 / 可能卡在开机）同一排、同一种形状：
            // 它们说的是同一件事，分开摆会像两类信息。FlowRow 负责小屏折行。
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { badgeSheet = shown },
                ) {
                    AppBadge(shown)
                }
                BadgeImpactTags(shown, onImpactClick = { badgeSheet = shown })
            }
        }

        // 社区盖的章：票够了才有。它不占单独一行、也不带说明文字——章是压在介绍那一层上的，
        // 多一行"社区盖的章 / N 票认定"就把盖章变成了又一条信息。没盖就什么都不画。
        val appliedStamp = stamp?.applied?.takeIf { it.isNotEmpty() }

        // 说明轮播优先展示已经通过的社区修正；原始说明紧随其后，再往后才是仍在投票的修正。
        // 默认停在第一页、不自动翻页：当前生效内容先可见，旧说明与候选改写都能左右滑查看。
        val originalDescription = app?.description?.takeIf { it.isNotBlank() }
            ?: fallback?.description?.takeIf { it.isNotBlank() }
        val publishedSource = stringResource(
            // 本机没装、说明来自总库那条时，仍然如实标「来自名单」，而不是假装是这台机器报的。
            if ((app?.descriptionTranslated ?: fallback?.translated) == true) {
                Res.string.description_translated_source
            } else {
                Res.string.description_source
            }
        )
        val pendingFixes = remember(fixes) { fixes.filter { !it.applied && it.body.isNotBlank() } }
        // 生效的那一条修正署上是谁提的、多少人认同。
        val appliedSource = appliedFix?.let { fix ->
            stringResource(
                    Res.string.app_fix_by,
                    fix.author.ifEmpty { stringResource(Res.string.posts_anon) },
                    fix.agrees,
                    fix.votes,
                )
        }
        // 这几页在这里拼，而不是塞进 `remember { buildList { } }`：`buildList` / `buildString` 的
        // lambda 不是可组合上下文，里面的 `stringResource` 编译不过。`let` / `map` 都是 inline，
        // 拆成这几步就还是可组合的（少一层缓存，换来能编译）。
        val sectionAbout = stringResource(Res.string.app_section_about)
        val sectionFix = stringResource(Res.string.app_section_fix)
        val anonAuthorName = stringResource(Res.string.posts_anon)
        val appliedPage = appliedFix?.body?.takeIf { it.isNotBlank() }?.let { body ->
            DescriptionPage(
                title = sectionFix,
                body = body,
                footnote = appliedSource.orEmpty(),
            )
        }
        val originalPage = originalDescription
            ?.takeIf { it != appliedFix?.body }
            ?.let { body ->
                DescriptionPage(
                    title = sectionAbout,
                    body = body,
                    footnote = publishedSource,
                )
            }
        val fixPages = pendingFixes.map { fix ->
            DescriptionPage(
                title = sectionFix,
                body = fix.body,
                footnote = fix.author.ifEmpty { anonAuthorName } +
                    stringResource(Res.string.app_fix_agree, fix.agrees, fix.votes) +
                    if (fix.missingVotes > 0) {
                        stringResource(Res.string.app_votes_needed, fix.missingVotes)
                    } else {
                        ""
                    },
            )
        }
        val descriptionPages = listOfNotNull(appliedPage, originalPage) + fixPages
        if (descriptionPages.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            // 章盖在**介绍这一层上面**：Box 叠一层，不占布局高度，所以有没有章，下面的卡片都
            // 停在原位。透明度 0.86 让底下的字还看得见——它是压上去的，不是贴上去的。
            Box(modifier = Modifier.fillMaxWidth()) {
                DescriptionCarousel(
                    pages = descriptionPages,
                    onExpand = { expandedPage = it },
                    onLongPress = onCopyDescription,
                )
                if (appliedStamp != null) {
                    StampMark(
                        text = appliedStamp,
                        size = 76.dp,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            // 往里收一点再压低一点：落在卡片右上角的空白处，压住标题行而不是正文。
                            .offset(x = (-10).dp, y = 8.dp),
                    )
                }
            }
        } else if (appliedStamp != null) {
            // 没有介绍可压（这个包连说明都没有）：那就单独画一枚，别让章凭空消失。
            Spacer(Modifier.height(8.dp))
            StampMark(
                text = appliedStamp,
                size = 76.dp,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }

        if (app != null) {
            Spacer(Modifier.height(10.dp))
            // 两个入口并排两张卡，标题就四个字：描述修正 / 级别修正。副行那句「几条在投票 /
            // 按档位投票」都去掉了：一眼要看的是"这两件事可以改"，不是先读一遍进度。
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FixCard(
                    title = stringResource(Res.string.app_section_desc_fix),
                    icon = Icons.Rounded.EditNote,
                    onClick = onOpenDescriptionFixes,
                    modifier = Modifier.weight(1f),
                )
                if (badge != null) {
                    FixCard(
                        title = stringResource(Res.string.app_section_level_fix),
                        icon = Icons.Rounded.Tune,
                        onClick = onOpenLevelFixes,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        VoteBlock(
            votes = votes,
            voteInitialLoad = voteInitialLoad,
            voteLoadFailed = voteLoadFailed,
            scope = scope,
            onScopeChange = onScopeChange,
            profile = profile,
            selectedSystem = selectedSystem,
            onSystemChange = onSystemChange,
            systemsExpanded = systemsExpanded,
            onSystemsExpandedChange = onSystemsExpandedChange,
            mine = mine,
            voting = voting,
            voteError = voteError,
            onVote = onVote,
        )
    }

    // 这一档的完整说明，点哪枚标签都是这一张：名单原话（这一档的定义）、删了会怎样，以及
    // 每一枚后果各自那句。原来按"点哪枚只看哪句"拆成两张，点「进阶」先看到「破坏功能」那枚
    // 标记，看着像点错了；合成一张之后一次就能读全。
    badgeSheet?.let { level ->
        CantaDialog(
            onDismissRequest = { badgeSheet = null },
            title = stringResource(level.nameRes),
            scrollable = true,
            buttons = {
                TextButton(onClick = { badgeSheet = null }) { Text(stringResource(Res.string.app_got_it)) }
            },
        ) {
            Text(
                text = stringResource(level.description),
                style = FlText.caption1,
                color = scheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = badgeRiskSummary(level),
                style = FlText.footnote.copy(fontWeight = FlText.emphasized),
                color = scheme.onSurface,
            )
            // 这一档带来的每一件后果：标记 + 它自己那句。推荐卸载 / 系统应用没有后果，这段不画。
            badgeImpacts(level).forEach { impact ->
                Spacer(Modifier.height(8.dp))
                BadgeImpactTag(impact)
                Spacer(Modifier.height(3.dp))
                Text(
                    text = impactExplanation(impact),
                    style = FlText.caption1,
                    color = scheme.onSurfaceVariant,
                )
            }
        }
    }

    // 轮播里点开的那一页的全文：卡片只放得下几行，读到一半被省略号截断时从这里看完整版。
    expandedPage?.let { page ->
        CantaDialog(
            onDismissRequest = { expandedPage = null },
            title = page.title,
            scrollable = true,
            buttons = {
                TextButton(onClick = { expandedPage = null }) { Text(stringResource(Res.string.app_close)) }
            },
        ) {
            io.github.samolego.canta.ui.component.text.UrlText(
                text = page.body,
                style = FlText.footnote,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = page.footnote,
                style = FlText.caption2,
                color = scheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * The two-sided vote: green "it was fine without it" against red "it broke something", as a bar,
 * the two counts, the phone the counts are for, and the two buttons that cast this install's vote.
 *
 * [scope] picks which counts are shown: 0 is this model and ROM version, 1 is every device. Both
 * are computed by the backend in one call, so switching costs nothing.
 */
@Composable
private fun VoteBlock(
    votes: PackageVotes,
    voteInitialLoad: Boolean,
    voteLoadFailed: Boolean,
    scope: Int,
    selectedSystem: String,
    onSystemChange: (String) -> Unit,
    systemsExpanded: Boolean,
    onSystemsExpandedChange: (Boolean) -> Unit,
    onScopeChange: (Int) -> Unit,
    profile: DeviceProfile?,
    mine: PackageVerdict?,
    voting: Boolean,
    voteError: String? = null,
    onVote: (PackageVerdict) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val systemVotes = votes.bySystem[selectedSystem]
    val canRemove = when (scope) {
        1 -> votes.allCanRemove
        2 -> systemVotes?.first ?: 0
        else -> votes.canRemove
    }
    val cannotRemove = when (scope) {
        1 -> votes.allCannotRemove
        2 -> systemVotes?.second ?: 0
        else -> votes.cannotRemove
    }
    // 「不知道」的票数：不是票，只用来写一句「N 人不知道」。scope 2 的 breakdown 后端同样带
    // 一份 unknown（没有就是 0），与 showed 的 yes/no 是同一个系统版本。
    val unknown = when (scope) {
        1 -> votes.allUnknown
        2 -> votes.bySystemUnknown[selectedSystem] ?: 0
        else -> votes.unknown
    }
    val total = canRemove + cannotRemove
    val share = if (total == 0) 0f else canRemove.toFloat() / total

    Column(modifier = Modifier.fillMaxWidth()) {
        // 一条分隔线：「只看本机 / 全部机型」这一组属于投票，不是上面那些说明的续行。
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp)
                .height(1.dp)
                .background(scheme.outlineVariant),
        )
        // Two pills instead of a segmented control: this sits inside the hero's own 16dp, and a
        // control with its own padding would end up too narrow to read.
        Row(verticalAlignment = Alignment.CenterVertically) {
            ScopePill(
                label = stringResource(Res.string.app_scope_device),
                selected = scope == 0,
                onClick = { onScopeChange(0) },
            )
            Spacer(Modifier.width(8.dp))
            ScopePill(
                label = stringResource(Res.string.app_scope_all),
                selected = scope == 1,
                onClick = { onScopeChange(1) },
            )
            Spacer(Modifier.width(8.dp))
            Box {
                ScopePill(
                    label = if (scope == 2) selectedSystem else stringResource(Res.string.app_scope_system),
                    selected = scope == 2,
                    onClick = { onSystemsExpandedChange(true) },
                )
                GlassDropdownMenu(
                    expanded = systemsExpanded,
                    onDismissRequest = { onSystemsExpandedChange(false) },
                ) {
                    if (votes.bySystem.isEmpty()) {
                        DropdownMenuItem(
                            text = { Text(stringResource(Res.string.app_no_system_data)) },
                            onClick = { onSystemsExpandedChange(false) },
                            enabled = false,
                        )
                    }
                    votes.bySystem.keys.sorted().forEach { system ->
                        DropdownMenuItem(
                            text = { Text(system) },
                            onClick = {
                                onSystemChange(system)
                                onSystemsExpandedChange(false)
                                onScopeChange(2)
                            },
                        )
                    }
                }
            }
        }

        // The bar: one track, split by what people said. Green is left, red is right, and the
        // split is the share of "can remove".
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp)
                .height(VOTE_BAR)
                .clip(RoundedCornerShape(percent = 50))
                .background(scheme.surfaceContainerHighest),
        ) {
            if (total > 0) {
                if (canRemove > 0) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .weight(canRemove.toFloat())
                            .background(CAN_REMOVE),
                    )
                }
                if (cannotRemove > 0) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .weight(cannotRemove.toFloat())
                            .background(CANNOT_REMOVE),
                    )
                }
            }
        }

        // The two counts, with their share of the bar right next to them: a number without the
        // other side is not a ratio, and the bar alone cannot be read to the vote.
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(Res.string.app_can_remove, canRemove) +
                if (total > 0) " · ${(share * 100).toInt()}%" else "",
                style = FlText.caption1.copy(fontWeight = FontWeight.W600),
                color = if (canRemove > 0) CAN_REMOVE else scheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = stringResource(Res.string.app_cannot_remove, cannotRemove) +
                if (total > 0) " · ${((1f - share) * 100).toInt()}%" else "",
                style = FlText.caption1.copy(fontWeight = FontWeight.W600),
                color = if (cannotRemove > 0) CANNOT_REMOVE else scheme.onSurfaceVariant,
            )
        }

        // Which phone the counts above are for, and how many votes are behind them.
        Text(
            text = buildString {
                append(
                    when (scope) {
                        1 -> stringResource(Res.string.app_all_models)
                        // The system list only ever holds this phone's own builds, so name the
                        // phone once here: "HyperOS 3" alone does not say whose HyperOS 3.
                        2 -> (profile?.displayModel.orEmpty().ifBlank { stringResource(Res.string.app_this_device) }) +
                            " · " + selectedSystem.ifBlank { stringResource(Res.string.app_scope_system) }
                        else -> profile?.shortLabel() ?: stringResource(Res.string.app_this_device)
                    }
                )
                append(stringResource(Res.string.app_total_votes, total))
                // 「不知道」不是票：它不进上面的比例，也不进这个总数，只单独说一句有多少人说了不知道——
                // 那几个人的意思是"这事儿我说不准"，不是"我投了第三方"。
                if (unknown > 0) {
                    append(stringResource(Res.string.app_unknown_votes, unknown))
                }
                when {
                    voteLoadFailed -> append(stringResource(Res.string.app_votes_load_failed))
                    voteInitialLoad -> append(stringResource(Res.string.app_votes_loading))
                    total == 0 && unknown == 0 -> append(stringResource(Res.string.app_no_votes))
                }
            },
            style = FlText.caption2,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp),
        )

        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            VoteButton(
                label = stringResource(Res.string.app_vote_yes),
                color = CAN_REMOVE,
                selected = mine == PackageVerdict.CAN_REMOVE,
                enabled = !voting,
                onClick = { onVote(PackageVerdict.CAN_REMOVE) },
            )
            Spacer(Modifier.width(8.dp))
            VoteButton(
                label = stringResource(Res.string.app_vote_no),
                color = CANNOT_REMOVE,
                selected = mine == PackageVerdict.CANNOT_REMOVE,
                enabled = !voting,
                onClick = { onVote(PackageVerdict.CANNOT_REMOVE) },
            )
            Spacer(Modifier.width(8.dp))
            // 「不知道」用中性色：它不是第三种结论，是一句"我拿不准"，别给它一个和两边并列的强色。
            VoteButton(
                label = stringResource(Res.string.app_vote_unknown),
                color = scheme.onSurfaceVariant,
                selected = mine == PackageVerdict.UNKNOWN,
                enabled = !voting,
                onClick = { onVote(PackageVerdict.UNKNOWN) },
            )
        }
        // 没投过、也没在投的时候一行字都不画：三个按钮本身就写着「可以删 / 不可以删 / 不知道」，
        // 底下再补一句「点选你的判断」是把同一件事说第二遍。
        val hint = when {
            voting -> stringResource(Res.string.app_voting)
            voteError != null -> voteError
            mine != null -> stringResource(Res.string.app_voted, mine.label)
            else -> ""
        }
        if (hint.isNotEmpty()) {
            Text(
                text = hint,
                style = FlText.caption2,
                color = if (voteError != null) scheme.error else scheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

/** 系统化模块的确认、执行与结果状态。 */
private sealed interface SystemizeStep {
    data object ConfirmConvert : SystemizeStep
    data object WorkingConvert : SystemizeStep
    data object Converted : SystemizeStep
    data object ConfirmRevert : SystemizeStep
    data object WorkingRevert : SystemizeStep
    data object Reverted : SystemizeStep
    data class Failed(val detail: String) : SystemizeStep
}

/**
 * 应用详情页里的 Root 系统化双按钮。
 *
 * 转换与撤销共用同一行；平台层负责 Root 模块，界面只负责确认、进度和结果。撤销只移除
 * UniCanta 建立的模块，原应用及数据仍在 `/data/app`，重启后恢复为普通用户应用。
 */
@Composable
private fun SystemizeAppAction(
    packageName: String,
    appName: String,
    appIsSystem: Boolean,
    initiallySystemized: Boolean,
    onSystemize: suspend (String) -> SystemizeOutcome,
    onRevertSystemize: (suspend (String) -> SystemizeOutcome)?,
    onRebootSystem: (suspend () -> SystemizeOutcome)?,
) {
    var managed by remember(packageName, initiallySystemized) { mutableStateOf(initiallySystemized) }
    var step by remember(packageName) { mutableStateOf<SystemizeStep?>(null) }
    var rebooting by remember(packageName) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun requestReboot() {
        val reboot = onRebootSystem ?: return
        rebooting = true
        scope.launch {
            val result = reboot()
            rebooting = false
            if (result.success) {
                step = null
            } else {
                step = SystemizeStep.Failed(result.detail.ifBlank { "未知错误" })
            }
        }
    }

    // 已预装系统应用不显示这组操作；转换过的包即使重启后成为系统应用，仍保留撤销入口。
    if (!appIsSystem || managed) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = { step = SystemizeStep.ConfirmConvert },
                modifier = Modifier.weight(1f),
                enabled = step == null && !rebooting && !appIsSystem && !managed,
            ) {
                Text(
                    stringResource(Res.string.systemize_action),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            OutlinedButton(
                onClick = { step = SystemizeStep.ConfirmRevert },
                modifier = Modifier.weight(1f),
                enabled = step == null && !rebooting && managed && onRevertSystemize != null,
            ) {
                Text(
                    stringResource(Res.string.systemize_revert_action),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }

    when (val current = step) {
        null -> Unit
        SystemizeStep.ConfirmConvert -> CantaDialog(
            onDismissRequest = { step = null },
            title = stringResource(Res.string.systemize_title),
            buttons = {
                TextButton(onClick = { step = null }) { Text(stringResource(Res.string.cancel)) }
                TextButton(
                    onClick = {
                        step = SystemizeStep.WorkingConvert
                        scope.launch {
                            val result = onSystemize(packageName)
                            if (result.success) {
                                managed = true
                                step = SystemizeStep.Converted
                            } else {
                                step = SystemizeStep.Failed(result.detail.ifBlank { "未知错误" })
                            }
                        }
                    },
                ) {
                    Text(stringResource(Res.string.systemize_confirm))
                }
            },
        ) {
            Text(stringResource(Res.string.systemize_confirm_body, appName))
        }
        SystemizeStep.WorkingConvert -> SystemizeWorkingDialog(
            title = stringResource(Res.string.systemize_title),
            message = stringResource(Res.string.systemize_running),
        )
        SystemizeStep.Converted -> SystemizeResultDialog(
            title = stringResource(Res.string.systemize_ready_title),
            message = stringResource(Res.string.systemize_ready_body, appName),
            rebooting = rebooting,
            onDismiss = { step = null },
            onReboot = if (onRebootSystem != null) ::requestReboot else null,
        )
        SystemizeStep.ConfirmRevert -> CantaDialog(
            onDismissRequest = { step = null },
            title = stringResource(Res.string.systemize_revert_title),
            buttons = {
                TextButton(onClick = { step = null }) { Text(stringResource(Res.string.cancel)) }
                TextButton(
                    onClick = {
                        val revert = onRevertSystemize ?: return@TextButton
                        step = SystemizeStep.WorkingRevert
                        scope.launch {
                            val result = revert(packageName)
                            if (result.success) {
                                managed = false
                                step = SystemizeStep.Reverted
                            } else {
                                step = SystemizeStep.Failed(result.detail.ifBlank { "未知错误" })
                            }
                        }
                    },
                    enabled = onRevertSystemize != null,
                ) {
                    Text(stringResource(Res.string.systemize_revert_confirm))
                }
            },
        ) {
            Text(stringResource(Res.string.systemize_revert_confirm_body, appName))
        }
        SystemizeStep.WorkingRevert -> SystemizeWorkingDialog(
            title = stringResource(Res.string.systemize_revert_title),
            message = stringResource(Res.string.systemize_revert_running),
        )
        SystemizeStep.Reverted -> SystemizeResultDialog(
            title = stringResource(Res.string.systemize_revert_ready_title),
            message = stringResource(Res.string.systemize_revert_ready_body, appName),
            rebooting = rebooting,
            onDismiss = { step = null },
            onReboot = if (onRebootSystem != null) ::requestReboot else null,
        )
        is SystemizeStep.Failed -> CantaDialog(
            onDismissRequest = { step = null },
            title = stringResource(Res.string.systemize_failed_title),
            buttons = {
                TextButton(onClick = { step = null }) {
                    Text(stringResource(Res.string.app_got_it))
                }
            },
        ) {
            Text(current.detail)
        }
    }
}

@Composable
private fun SystemizeWorkingDialog(title: String, message: String) {
    CantaDialog(
        onDismissRequest = {},
        title = title,
        dismissible = false,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(10.dp))
            Text(message)
        }
    }
}

@Composable
private fun SystemizeResultDialog(
    title: String,
    message: String,
    rebooting: Boolean,
    onDismiss: () -> Unit,
    onReboot: (() -> Unit)?,
) {
    CantaDialog(
        onDismissRequest = { if (!rebooting) onDismiss() },
        title = title,
        dismissible = !rebooting,
        buttons = {
            TextButton(onClick = onDismiss, enabled = !rebooting) {
                Text(stringResource(Res.string.systemize_reboot_later))
            }
            if (onReboot != null) {
                TextButton(onClick = onReboot, enabled = !rebooting) {
                    Text(
                        stringResource(
                            if (rebooting) Res.string.systemize_rebooting
                            else Res.string.systemize_reboot_now,
                        ),
                    )
                }
            }
        },
    ) {
        Text(message)
    }
}

/**
 * 头部那行「可卸 · 停用被拒」。
 *
 * 用的是列表里同一份判断（[capabilityOf]），两处不会给出两个答案。只留结论，不写原因：
 * 原因那句平均二十多个字，摆在这里会把版本号、档位标签一起挤下去；想知道为什么的人，
 * 在列表里那两枚「可卸 / 停用」标记上点一下就能看到同一条说法。
 */
@Composable
private fun CapabilityLine(capability: PackageCapability) {
    val scheme = MaterialTheme.colorScheme
    val blocked = capability.uninstall == CapabilityVerdict.BLOCKED ||
        capability.disable == CapabilityVerdict.BLOCKED
    Text(
        text = "${capability.uninstall.word("卸")} · ${capability.disable.word("停用")}",
        style = FlText.caption2,
        color = if (blocked) CANNOT_REMOVE else scheme.onSurfaceVariant,
    )
}

/**
 * 三档各自的说法，动词由调用方给。
 *
 * 刻意压到两三个字：「卸被拒」比「这台机器上要动它只能卸载」短十倍，而后者正是原来那行
 * 把版本号和档位标签挤出屏幕的原因。
 */
@Composable
private fun CapabilityVerdict.word(action: String): String = when (this) {
    CapabilityVerdict.ALLOWED -> stringResource(Res.string.app_cap_allowed, action)
    CapabilityVerdict.UNSURE -> "$action?"
    CapabilityVerdict.BLOCKED -> stringResource(Res.string.app_cap_blocked, action)
}

/**
 * Whether this app is still on the phone, as a state of its own: a coloured dot and a word on a
 * tinted capsule, green while it is there and red once it is gone. A grey "状态未知" stands in while
 * the app list has not been read yet — the page can be opened from a link before it is.
 */
@Composable
private fun UninstallStatus(app: AppInfo?) {
    val scheme = MaterialTheme.colorScheme
    val uninstalled = app?.isUninstalled == true
    val color = when {
        app == null -> scheme.onSurfaceVariant
        uninstalled -> CANNOT_REMOVE
        else -> CAN_REMOVE
    }
    val label = when {
        app == null -> stringResource(Res.string.app_state_unknown)
        uninstalled -> stringResource(Res.string.app_state_uninstalled)
        else -> stringResource(Res.string.app_state_installed)
    }
    StateCapsule(color = color, label = label)
}

/**
 * 「已停用」：包还在手机上，但被关掉了（系统里停用，或者 suspend 暂停）。
 *
 * 与 [UninstallStatus] 同一副样子，所以两枚摆在一起读起来是「还在这台机器上」+「但没开着」，
 * 而不是两个互不相干的标签。颜色用 tertiary，与列表里那枚「DISABLED」徽标一致。
 */
@Composable
private fun DisabledStatus() {
    StateCapsule(
        color = MaterialTheme.colorScheme.tertiary,
        label = stringResource(Res.string.app_state_disabled),
    )
}

/** 状态胶囊：一个圆点加一句话，颜色说明这一档是好是坏。 */
@Composable
private fun StateCapsule(color: Color, label: String) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(color.copy(alpha = 0.12f))
            .padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(color),
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = label,
            style = FlText.caption2.copy(fontWeight = FlText.emphasized),
            color = color,
            maxLines = 1,
        )
    }
}

/**
 * 这个应用右边那个按钮：还在手机上就是「卸载」，已经没了就是「恢复」。
 *
 * 形状和颜色与 [UninstallStatus] 同一套，所以一行里读起来是「状态 + 动作」，而不是两个互不
 * 相干的小玩意儿。真正发生的事不在这里：点击只是把动作交给同一个 view model，确认、规则、
 * 生物识别的提示都由列表页用的那套代码画出来。
 */
@Composable
private fun UninstallAction(
    uninstalled: Boolean,
    onUninstall: (() -> Unit)?,
    onReinstall: (() -> Unit)?,
) {
    val onClick = (if (uninstalled) onReinstall else onUninstall) ?: return
    val color = if (uninstalled) CAN_REMOVE else CANNOT_REMOVE
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(color.copy(alpha = 0.14f))
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(
                if (uninstalled) Res.string.app_restore else Res.string.app_uninstall,
            ),
            style = FlText.caption1.copy(fontWeight = FlText.emphasized),
            color = color,
            maxLines = 1,
        )
    }
}

/**
 * What can replace this app: the catalog entry's own tile, its name, and a plain "推荐替换" with the
 * arrow that says the tap goes somewhere. The catalog ships no images, so the tile is the entry's
 * mark on its accent colour — the same tile the recommendations page draws.
 */
@Composable
private fun ReplacementRow(suggestion: RecommendedApp, onOpen: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val accent = remember(suggestion.accent, suggestion.id) { recommendationAccent(suggestion) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(FlSurfaceLevel.Page.raised.colorOf(scheme))
            .clickable(onClick = onOpen)
            .padding(horizontal = 9.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(
                    Brush.linearGradient(
                        listOf(lerp(accent, Color.White, 0.18f), lerp(accent, Color.Black, 0.18f)),
                    ),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = suggestion.tileMark,
                color = Color.White,
                fontSize = if (suggestion.tileMark.length > 1) 11.sp else 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
        Spacer(Modifier.width(9.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(Res.string.app_recommend_swap),
                style = FlText.caption2.copy(fontWeight = FlText.emphasized),
                color = scheme.primary,
                maxLines = 1,
            )
            Text(
                text = suggestion.name,
                style = FlText.footnote.copy(fontWeight = FlText.emphasized),
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(6.dp))
        Text(
            text = stringResource(Res.string.app_take_a_look),
            style = FlText.caption2,
            color = scheme.primary,
            maxLines = 1,
        )
        Spacer(Modifier.width(2.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
            contentDescription = null,
            modifier = Modifier.size(14.dp),
            tint = scheme.primary,
        )
    }
}

/** The accent the catalog entry names, or the theme's own colour when it names none it can parse. */
private fun recommendationAccent(app: RecommendedApp): Color {
    val hex = app.accent.removePrefix("#").trim()
    if (hex.length == 6) {
        val value = hex.toLongOrNull(16)
        if (value != null) return Color(0xFF000000 or value)
    }
    return Color(0xFF7A6FF0)
}

/** 轮播里的一页：现在生效的那段说明，或者社区提的一条改写。 */
private data class DescriptionPage(
    val title: String,
    val body: String,
    val footnote: String,
)

/** 轮播卡片的高度：几页一样高，往左滑的时候版面不会一顿一顿地跳。 */
private val DESCRIPTION_PAGE_HEIGHT = 116.dp

/**
 * 应用说明的轮播：第一页是现在生效的那段说明，后面每页是一条社区提的改写。
 *
 * 默认停在第一页，**不自动翻页**：这一段是要读的，自动翻等于替人决定他看到哪一版。想知道
 * 别人怎么改的，往左滑一下就是。卡片只放得下四行，点一下看全文（[onExpand]）。
 *
 * 卡片和下面那两张「修正」入口一样宽：页距交给 `pageSpacing`，不靠页自己的内边距去凑——
 * 用内边距的时候可见页左右各让出 3dp，整张卡就比下面的卡窄一圈，一眼看得出来没对齐。
 */
@Composable
private fun DescriptionCarousel(
    pages: List<DescriptionPage>,
    onExpand: (DescriptionPage) -> Unit,
    onLongPress: (String) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val pager = rememberPagerState(pageCount = { pages.size })
    Column(modifier = Modifier.fillMaxWidth()) {
        HorizontalPager(
            state = pager,
            pageSpacing = 6.dp,
            // 高度写死在这一层：页内的高度不参与测量，滑到短一点的修正时版面不会缩一下。
            modifier = Modifier
                .fillMaxWidth()
                .height(DESCRIPTION_PAGE_HEIGHT),
        ) { index ->
            val page = pages[index]
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(12.dp))
                    .background(FlSurfaceLevel.Page.raised.colorOf(scheme))
                    .combinedClickable(
                        onClick = { onExpand(page) },
                        onLongClickLabel = stringResource(Res.string.store_copy_content),
                        onLongClick = { onLongPress(page.body) },
                    )
                    .padding(horizontal = 12.dp, vertical = 9.dp),
            ) {
                // 标题在左，来源 / 署名在右：这一行原本右边是「点开看全文」那句提示，而整张卡
                // 本来就点得开——提示删掉，位置让给真正有用的那一句。
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = page.title,
                        style = FlText.caption2.copy(fontWeight = FlText.emphasized),
                        color = scheme.primary,
                        maxLines = 1,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = page.footnote,
                        style = FlText.caption2,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    text = page.body,
                    style = FlText.footnote,
                    color = scheme.onSurface,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (pages.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                pages.indices.forEach { index ->
                    Box(
                        modifier = Modifier
                            .padding(end = 4.dp)
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(
                                if (index == pager.currentPage) scheme.primary else scheme.outlineVariant,
                            ),
                    )
                }
                Spacer(Modifier.weight(1f))
                Text(
                    text = stringResource(Res.string.app_pager, pager.currentPage + 1, pages.size),
                    style = FlText.caption2,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * 一枚后果标记点开后要说的话。
 *
 * 只说**这一枚**：`badgeRiskSummary` 是"这一档会怎样"的合订本，两枚都在里面；点单枚的人要的是
 * "我会破坏什么"或"我会不会开不了机"，把另一件也念一遍只会让他以为两张弹窗是一张。
 */
@Composable
private fun impactExplanation(impact: BadgeImpact): String = when (impact) {
    BadgeImpact.BREAKS_FEATURES ->
        stringResource(Res.string.app_risk_deps)
    BadgeImpact.BOOTLOOP ->
        stringResource(Res.string.app_risk_bootloop)
}

/**
 * 描述修正 / 级别修正的入口卡：一枚图标 + 标题。
 *
 * 两张并排，是因为它们是同一个问题「这条信息不对」的两个方向：说明写错了，或者档位标错了。
 * 原来每张下面还有一行副标题（几条在投票 / 按档位投票），读起来像进度条，挡住了这两个入口
 * 本身要表达的"点这里就能改"。
 */
@Composable
private fun FixCard(
    title: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(FlSurfaceLevel.Page.raised.colorOf(scheme))
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 图标装在一枚淡主色的圆角方块里：两颗入口并排时，光杆小图标会读成句首的标点。
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(scheme.primary.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(15.dp),
                tint = scheme.primary,
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = title,
            style = FlText.caption1.copy(fontWeight = FlText.emphasized),
            color = scheme.onSurface,
            maxLines = 1,
        )
    }
}

/** One scope choice: filled once picked, a raised page surface while not. */
@Composable
private fun ScopePill(label: String, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Text(
        text = label,
        style = FlText.caption1.copy(
            fontWeight = if (selected) FontWeight.W600 else FontWeight.Normal,
        ),
        color = if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(if (selected) scheme.primary else FlSurfaceLevel.Page.raised.colorOf(scheme))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

/** One side of the vote: outlined until this install picked it, filled once it did. */
@Composable
private fun VoteButton(
    label: String,
    color: Color,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(if (selected) color else FlSurfaceLevel.Page.raised.colorOf(scheme))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selected) {
            FlGlyphIconInline(glyph = FlGlyphs.checkCircle, tint = Color.White)
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = label,
            style = FlText.footnote.copy(fontWeight = FlText.emphasized),
            color = if (selected) Color.White else scheme.onSurface,
        )
    }
}

/** A review this install wrote, shown while the community thread has nothing to say. */
@Composable
private fun ReviewRow(review: AppReview) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(MaterialTheme.shapes.medium)
            .drawBehind { drawRect(FlSurfaceLevel.Page.raised.colorOf(scheme)) }
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Every review carries an avatar: the reviewer's picture when we can address it, and the
            // first character of the signature otherwise. A signature is either a chosen name or the
            // install code, and the unnamed form is `#10000` — strip the `#` and that number *is* the
            // identity the picture lives under. A chosen name cannot be turned into an address, so it
            // keeps the letter instead of asking the image bed for a page that cannot exist.
            val reviewerOwner = review.author.trim().removePrefix("#")
                .takeIf { it.isNotEmpty() && it.all(Char::isDigit) }
                .orEmpty()
            PersonAvatar(
                name = review.author,
                owner = reviewerOwner,
                size = 24.dp,
                background = scheme.secondaryContainer,
                letterColor = scheme.onSecondaryContainer,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = review.author,
                style = FlText.caption1.copy(fontWeight = FlText.emphasized),
                color = scheme.onSurface,
            )
            Spacer(Modifier.width(8.dp))
            // The phone and its Android version: a review is only worth as much as the
            // device it was written on.
            val device = review.deviceLabel
            if (device.isNotEmpty()) {
                Text(
                    text = device,
                    style = FlText.caption2,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.weight(1f))
            if (review.removable) {
                Text(
                    text = stringResource(Res.string.app_removable),
                    style = FlText.caption2,
                    color = scheme.primary,
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        // The same size the community comment list uses for a comment: a review and a comment are
        // the same kind of thing to read, and two sizes for them would read as two kinds.
        Text(text = review.body, style = FlText.subheadline, color = scheme.onSurface)
    }
}

@Composable
private fun SectionHeading(text: String) {
    Text(
        text = text,
        style = FlText.headline,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun FlGlyphIconInline(
    glyph: io.github.samolego.canta.ui.fl.FlGlyph,
    tint: androidx.compose.ui.graphics.Color,
) {
    io.github.samolego.canta.ui.fl.FlGlyphIcon(glyph = glyph, size = 16.dp, tint = tint, fill = 1f)
}

/**
 * The thread narrowed to the device scope the page is showing.
 *
 * [scope] 1 is every model and keeps the whole thread; [scope] 0 keeps only what this exact phone
 * wrote; 2 keeps this phone on the picked build. A comment stored before the device was kept has no
 * model to compare with, so it stays in — unknown is not the same as another phone. An unknown
 * [model] (the profile was not read yet) also leaves the thread whole rather than emptying it.
 */
private fun scopedToDevice(
    comments: List<PlanComment>,
    scope: Int,
    system: String,
    model: String,
): List<PlanComment> = when {
    scope == 1 || model.isBlank() -> comments
    else -> comments.filter { comment ->
        val sameModel = comment.deviceModel.isBlank() ||
            comment.deviceModel.equals(model, ignoreCase = true)
        sameModel && (
            scope != 2 || system.isBlank() ||
                comment.systemName.equals(system, ignoreCase = true)
            )
    }
}

private fun formatSize(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1) "${(mb * 10).toInt() / 10.0} MB" else "${bytes / 1024} KB"
}

/**
 * The plans that hold this app, as a drawer over the page.
 *
 * It is a drawer and not a section of the page because the page is read top to bottom for one
 * answer — "can this phone live without it" — and the plans are a *branch* off that answer: what a
 * reader does after a green vote, when they want a whole set somebody already proved. Putting them
 * in the scroll would either bury them under the thread or push the thread down for everyone who
 * came for the votes. One tap on a row opens that plan.
 */
@Composable
private fun RelatedPlansPanel(
    plans: List<CommunityPlan>,
    widerPlans: List<CommunityPlan>,
    loading: Boolean,
    widerLoading: Boolean,
    onOpenPlan: (Long) -> Unit,
    onClose: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val total = plans.size + widerPlans.size
    var highlightMine by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        // 打开抽屉时用红框闪三秒提示「本机型」，随后自动消失。
        repeat(10) {
            delay(300)
            highlightMine = !highlightMine
        }
        highlightMine = false
    }
    Surface(
        modifier = Modifier
            .fillMaxHeight()
            .fillMaxWidth(0.86f)
            .widthIn(max = 380.dp),
        color = scheme.surfaceContainerHigh,
        // Rounded on the side it slides in from: the edge it came out of, not the one it is
        // attached to.
        shape = RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                // The panel reaches the top of the screen on purpose; the status bar's own height
                // is what keeps the title clear of the clock.
                .padding(top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(Res.string.app_in_plans_a11y),
                        style = FlText.subheadline,
                        color = scheme.onSurface,
                    )
                    Text(
                        // 两层的数都说出来：本机型 0、全社区 37 的时候，读者该看到的正是这一句，
                        // 而不是「本机型还没有这样的方案」那一句像结论的话。
                        text = when {
                            loading && widerLoading -> stringResource(Res.string.app_plans_loading)
                            total == 0 && !loading && !widerLoading -> stringResource(Res.string.app_plans_none)
                            else -> stringResource(Res.string.app_plans_counts, plans.size, widerPlans.size)
                        },
                        style = FlText.caption2,
                        color = scheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onClose) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(Res.string.app_close),
                        modifier = Modifier.size(16.dp),
                        tint = scheme.onSurfaceVariant,
                    )
                }
            }
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                item("mine-section") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                            .then(
                                if (highlightMine) {
                                    Modifier.border(1.5.dp, Color.Red, RoundedCornerShape(8.dp))
                                } else {
                                    Modifier
                                },
                            ),
                    ) {
                        SectionLabel(
                            title = stringResource(Res.string.app_plans_this_model),
                            hint = if (plans.isEmpty()) {
                                if (loading) {
                                    stringResource(Res.string.app_plans_loading_model)
                                } else {
                                    stringResource(Res.string.app_plans_model_empty)
                                }
                            } else {
                                stringResource(Res.string.app_plans_model_sub)
                            },
                        )
                        plans.forEach { plan ->
                            RelatedPlanRow(plan = plan, onOpen = { onOpenPlan(plan.id) })
                        }
                    }
                }
                item("wider-header") {
                    SectionLabel(
                        title = stringResource(Res.string.app_plans_community),
                        hint = if (widerPlans.isEmpty()) {
                            if (widerLoading) {
                        stringResource(Res.string.app_plans_loading_community)
                    } else {
                        stringResource(Res.string.app_plans_community_empty)
                    }
                        } else {
                            stringResource(Res.string.app_plans_community_sub)
                        },
                    )
                }
                items(widerPlans, key = { "wider-${it.id}" }) { plan ->
                    RelatedPlanRow(plan = plan, showDevice = true, onOpen = { onOpenPlan(plan.id) })
                }
            }
        }
    }
}

/** 抽屉里两层之间的分隔标题：说清这一批是按什么筛出来的。 */
@Composable
private fun SectionLabel(title: String, hint: String) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
    ) {
        Text(
            text = title,
            style = FlText.caption1.copy(fontWeight = FontWeight.SemiBold),
            color = scheme.onSurface,
        )
        Text(text = hint, style = FlText.caption2, color = scheme.outline)
    }
}

/** One plan in the drawer: its name, and the numbers that say whether it is worth opening. */
@Composable
private fun RelatedPlanRow(plan: CommunityPlan, showDevice: Boolean = false, onOpen: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(horizontal = 16.dp, vertical = 9.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = plan.title,
                style = FlText.footnote.copy(fontWeight = FontWeight.SemiBold),
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(6.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = null,
                modifier = Modifier.size(13.dp),
                tint = scheme.outline,
            )
        }
        Text(
            // The package count leads: a plan that holds forty packages is a different thing from
            // one that holds five, and that is the number the drawer is compared on.
            text = buildString {
                append(stringResource(Res.string.app_plan_meta, plan.packages.size, plan.votes, plan.comments))
                val author = plan.authorName
                if (author.isNotEmpty()) append(" · @$author")
                // 全社区那一批要写出是哪台手机：同一份包在一台老机型上验证过，拿到本机型上是参考，
                // 不是承诺，读者得能看见这个差别。
                if (showDevice) {
                    val device = plan.deviceLabel
                    if (device.isNotBlank()) append(" · $device")
                }
            },
            style = FlText.caption2,
            color = scheme.outline,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
