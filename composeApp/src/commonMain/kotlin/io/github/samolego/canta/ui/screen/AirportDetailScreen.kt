package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.core.SiteProbeReason
import io.github.samolego.canta.core.SiteProbeResult
import io.github.samolego.canta.data.community.AirportSavedStore
import io.github.samolego.canta.data.community.CommentOrder
import io.github.samolego.canta.data.community.COMMENT_KIND_AIRPORT
import io.github.samolego.canta.data.community.FavoriteKind
import io.github.samolego.canta.data.community.FavoriteUpdateStore
import io.github.samolego.canta.data.community.FIRST_REPLY_BATCH
import io.github.samolego.canta.data.community.appFavoriteVersion
import io.github.samolego.canta.data.community.NEXT_REPLY_BATCH
import io.github.samolego.canta.data.community.PlanComment
import io.github.samolego.canta.data.community.PlanRepository
import io.github.samolego.canta.data.community.inOrder
import io.github.samolego.canta.data.community.withAnchorFirst
import io.github.samolego.canta.data.community.threads
import io.github.samolego.canta.data.community.updatedComment
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import io.github.samolego.canta.data.recommend.AirportTags
import io.github.samolego.canta.data.imagebed.ImageBed
import io.github.samolego.canta.data.recommend.AirportCatalog
import io.github.samolego.canta.data.recommend.AirportListCache
import io.github.samolego.canta.data.recommend.money
import io.github.samolego.canta.data.recommend.normalizeAirportName
import io.github.samolego.canta.data.recommend.CatalogAirport
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.ad_open_in_app
import io.github.samolego.canta.generated.resources.ad_save_a11y
import io.github.samolego.canta.generated.resources.ad_unsave_a11y
import io.github.samolego.canta.generated.resources.airport_comment_empty
import io.github.samolego.canta.generated.resources.airport_detail_intro
import io.github.samolego.canta.generated.resources.airport_detail_loading
import io.github.samolego.canta.generated.resources.airport_detail_missing
import io.github.samolego.canta.generated.resources.airport_detail_open_site
import io.github.samolego.canta.generated.resources.airport_detail_shared_by
import io.github.samolego.canta.generated.resources.airport_detail_subscribe_copy
import io.github.samolego.canta.generated.resources.airport_detail_subscribe_get
import io.github.samolego.canta.generated.resources.airport_detail_subscribe_note
import io.github.samolego.canta.generated.resources.airport_detail_title
import io.github.samolego.canta.generated.resources.airport_detail_worth
import io.github.samolego.canta.generated.resources.airport_field_devices
import io.github.samolego.canta.generated.resources.airport_field_price
import io.github.samolego.canta.generated.resources.airport_field_protocols
import io.github.samolego.canta.generated.resources.airport_field_site
import io.github.samolego.canta.generated.resources.airport_field_speed
import io.github.samolego.canta.generated.resources.airport_field_traffic
import io.github.samolego.canta.generated.resources.comment_section_title
import io.github.samolego.canta.generated.resources.plan_comment_send
import io.github.samolego.canta.generated.resources.recommend_close
import io.github.samolego.canta.generated.resources.recommend_detail_back
import io.github.samolego.canta.generated.resources.ad_agrees
import io.github.samolego.canta.generated.resources.ad_amount
import io.github.samolego.canta.generated.resources.ad_catalog
import io.github.samolego.canta.generated.resources.ad_check_network
import io.github.samolego.canta.generated.resources.ad_check_network_short
import io.github.samolego.canta.generated.resources.ad_comments_backend
import io.github.samolego.canta.generated.resources.ad_comments_failed
import io.github.samolego.canta.generated.resources.ad_current
import io.github.samolego.canta.generated.resources.ad_delete_body
import io.github.samolego.canta.generated.resources.ad_delete_comment
import io.github.samolego.canta.generated.resources.ad_device_limit
import io.github.samolego.canta.generated.resources.ad_devices
import io.github.samolego.canta.generated.resources.ad_down
import io.github.samolego.canta.generated.resources.ad_link_copied
import io.github.samolego.canta.generated.resources.ad_link_failed
import io.github.samolego.canta.generated.resources.ad_list_failed
import io.github.samolego.canta.generated.resources.ad_monthly
import io.github.samolego.canta.generated.resources.ad_monthly_value
import io.github.samolego.canta.generated.resources.ad_no_identity
import io.github.samolego.canta.generated.resources.ad_no_rating
import io.github.samolego.canta.generated.resources.ad_offline_comments
import io.github.samolego.canta.generated.resources.ad_offline_detail
import io.github.samolego.canta.generated.resources.ad_offline_rating
import io.github.samolego.canta.generated.resources.ad_offline_send
import io.github.samolego.canta.generated.resources.ad_offline_vote
import io.github.samolego.canta.generated.resources.ad_open_url
import io.github.samolego.canta.generated.resources.ad_period
import io.github.samolego.canta.generated.resources.ad_plan_fallback
import io.github.samolego.canta.generated.resources.ad_plans_n
import io.github.samolego.canta.generated.resources.ad_rating_failed
import io.github.samolego.canta.generated.resources.ad_ratings
import io.github.samolego.canta.generated.resources.ad_reading
import io.github.samolego.canta.generated.resources.ad_send_failed
import io.github.samolego.canta.generated.resources.ad_send_failed_hint
import io.github.samolego.canta.generated.resources.ad_signup_entry
import io.github.samolego.canta.generated.resources.ad_speed
import io.github.samolego.canta.generated.resources.ad_tag_big
import io.github.samolego.canta.generated.resources.ad_tag_cheap
import io.github.samolego.canta.generated.resources.ad_tag_long
import io.github.samolego.canta.generated.resources.ad_tag_metered
import io.github.samolego.canta.generated.resources.ad_tag_yearly
import io.github.samolego.canta.generated.resources.ad_traffic
import io.github.samolego.canta.generated.resources.ad_unmarked
import io.github.samolego.canta.generated.resources.ad_up
import io.github.samolego.canta.generated.resources.ad_vote_failed
import io.github.samolego.canta.generated.resources.ad_vote_first
import io.github.samolego.canta.generated.resources.ct_image_upload_failed
import io.github.samolego.canta.generated.resources.delete
import io.github.samolego.canta.ui.component.CantaDialog
import io.github.samolego.canta.ui.component.CommentComposer
import io.github.samolego.canta.ui.component.CommentOrderRow
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.ui.component.commentThreads
import io.github.samolego.canta.ui.component.rememberCommentAnchorHighlight
import io.github.samolego.canta.ui.component.dismissInputOnTap
import io.github.samolego.canta.ui.component.threadKey
import io.github.samolego.canta.ui.component.text.UrlText
import io.github.samolego.canta.ui.fl.FlSurfaceLevel
import io.github.samolego.canta.ui.fl.colorOf
import io.github.samolego.canta.util.DeviceProfile
import io.github.samolego.canta.util.IdentitySetup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource

/** 详情格里左边那一列标签的宽度：六格里最长的是「设备数」，固定下来才对得齐。 */
private val FieldLabelWidth = 56.dp

/**
 * 一条机场的整页：名字、类型、票数、五星，六格参数，一段介绍，一个去官网的入口，以及下面的评论区。
 *
 * 为什么从弹窗改成整页（用户的原话是「我不是让你改成单独页面吗，就跟那个应用详情和方案详情的
 * 那种页面一样，可以交流的」）：评论要读、要回、要滚，弹窗高度有限、外面还压着一层遮罩，
 * 回一句要跟滚动条抢；应用详情页和方案详情页怎么画评论，这里就怎么画。
 *
 * 数据来源是 [PlanRepository.airports] 的列表，按 [airportId] 找出这一条——和方案详情页
 * 从列表里按 id 捞是同一条路子，代价是每次进来要拉一趟列表；换来的是"后端没有单条查询"
 * 这件事不必假装存在。列表没拉到、或里面没有这一条，页面说一句、给一个返回，不会崩。
 *
 * [state] 是列表那一页手里的同一份机场快照：进来先用它把这一条摆上（不闪"没找到"），投票 /
 * 打分 / 取到订阅之后写回它——返回列表时票数、订阅都是新的，不必等它重拉一遍。
 *
 * 评论走机场专用的那一对函数（[PlanRepository.airportComments] / [PlanRepository.commentOnAirport]），
 * 不是通用 `comment`：机场的评论在后端有自己的表与迁移，换一条路等于把已有的那些评论藏起来。
 *
 * @param repository 社区后端；null 时页面只说明"没连上"。
 * @param state 列表那一页的跨格状态（见 [AirportTabState]）：进页先读、改完写回。
 * @param author 署名；[authorId] 为空时也当身份用。
 * @param authorId 身份号：投票、打分、评论都挂在它上面。
 * @param token 证明这个身份号的秘密；删除自己写的评论要它。
 * @param profile 本机机型与系统。发评论时一起交给后端，别人看到的评论行才有「Redmi K70 · HyperOS 2」
 *   那一列——取法与 [AppDetailScreen]、方案详情页相同（都是 `CantaHandler.deviceProfile()`）；拿不到时
 *   是 null，那时评论就不带这一列，而不是写一个假机型。
 * @param onOpenUploader 点「由 X 分享」时去哪：分享者的主页（`Screen.Uploader`）。null 或那条没有身份号
 *   时这一行只是文字，"该不该信他分享的其他几条"就走不过去。
 */
@Composable
fun AirportDetailScreen(
    airportId: Long,
    repository: PlanRepository?,
    platform: CantaPlatform,
    state: AirportTabState,
    author: String = "",
    authorId: String = "",
    token: String = "",
    /** 本机机型与系统：发评论时带上，评论行才有那一列机型 / 系统（见上面的 `@param`）。 */
    profile: DeviceProfile? = null,
    /** 点分享者那一行去哪：他的主页（见上面的 `@param`）。 */
    onOpenUploader: ((String) -> Unit)? = null,
    /** 点评论头像去哪：那个人的主页；评论带身份号时才触发。 */
    onOpenProfile: ((String) -> Unit)? = null,
    onNavigateBack: () -> Unit = {},
    /** 名字与头像设过了没有：没设过这条线程收不了评论（见 [IdentitySetup]）。 */
    setupGate: IdentitySetup = IdentitySetup.UNSET,
    /**
     * 从「我的评论 / 最近评论」点进来的那一条：进页后滚到评论区、展开它的回复、连闪两下。
     *
     * 0 表示普通打开。没有这一格时这里也和以前一样，只是落在页面顶部。
     */
    focusCommentId: Long = 0L,
    /**
     * 身份读出来了没有：首帧 `author` / `authorId` 还是空串（挂起读取），这时先不发那一趟
     * 「整份列表」请求——`who` 一变真值 effect 就会重启并把它取消掉，而取消会被当成"没答上"
     * （见 `PlanRepository.call`），页面上就闪一句「详情没拉到」。
     */
    identityReady: Boolean = true,
    /** 收藏的机场编号（本机）；null 表示这一处不提供收藏按钮。 */
    savedAirports: AirportSavedStore? = null,
    /** 收藏更新基线：有新评论时亮红点，打开详情后熄灭。 */
    favoriteUpdates: FavoriteUpdateStore? = null,
    /** 收藏 / 取消收藏之后调一次：上层把收藏同步到服务端（邮件提醒用）。 */
    onSavedAirportsChanged: () -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    // 下面这些提示在回调 / 协程里赋值，那里读不了 stringResource，先在这里取好。
    val txtOfflineDetail = stringResource(Res.string.ad_offline_detail)
    val txtListFailed = stringResource(Res.string.ad_list_failed)
    val txtOfflineComments = stringResource(Res.string.ad_offline_comments)
    val txtCommentsFailed = stringResource(Res.string.ad_comments_failed)
    val txtOfflineVote = stringResource(Res.string.ad_offline_vote)
    val txtVoteFailed = stringResource(Res.string.ad_vote_failed)
    val txtCheckNetwork = stringResource(Res.string.ad_check_network)
    val txtCheckNetworkShort = stringResource(Res.string.ad_check_network_short)
    val txtOfflineRating = stringResource(Res.string.ad_offline_rating)
    val txtRatingFailed = stringResource(Res.string.ad_rating_failed)
    val txtLinkCopied = stringResource(Res.string.ad_link_copied)
    val txtLinkFailed = stringResource(Res.string.ad_link_failed)
    val txtVoteFirst = stringResource(Res.string.ad_vote_first)
    val txtOfflineSend = stringResource(Res.string.ad_offline_send)
    val txtSendFailed = stringResource(Res.string.ad_send_failed)
    val txtSendFailedHint = stringResource(Res.string.ad_send_failed_hint)
    val txtImageUploadFailed = stringResource(Res.string.ct_image_upload_failed)

    val who = remember(authorId, author) { authorId.ifEmpty { author } }
    val authorLabel = author.ifEmpty { "u-anon" }

    // 列表刚刚画过这一条：先摆上它，页面第一帧就有内容，也不会闪一句"没找到"。
    // 冷启动直接进详情（进程被回收过、列表还没画）时退一步读盘上那份缓存，仍然是立刻有内容。
    var entry by remember(airportId) {
        mutableStateOf(
            state.airports.firstOrNull { it.id == airportId }
                ?: AirportListCache.read(who).firstOrNull { it.id == airportId },
        )
    }
    var loading by remember(airportId) { mutableStateOf(entry == null) }
    // 这个机场有没有被本机收藏：星标按钮读它，收藏页「机场」栏读同一份 [AirportSavedStore]。
    var airportSaved by remember(airportId, savedAirports) { mutableStateOf(savedAirports?.isSaved(airportId) == true) }
    /** 这一趟没拿到（网络 / 后端）：和"列表里没有这一条"是两件事。 */
    var loadError by remember(airportId) { mutableStateOf<String?>(null) }
    /** 正在进行的那一件事；同一时刻只发一趟。 */
    var busy by remember(airportId) { mutableStateOf(false) }
    /** 已经取到的订阅链接；再点一次就是复制它，不再跑网络。 */
    var subscribeUrl by remember(airportId) {
        mutableStateOf(state.subscriptions[airportId].orEmpty())
    }
    /**
     * 参考价目里同名的那一条：价格 / 流量 / 速度 / 设备。
     *
     * 详情页原来只有社区那份 `detail`，而它多数是空的（上传的人没填）。价目那份是整理过的，
     * 按名字对上就用它把空格补上——用户要的"参数直接放到详情里"就是这一步。
     */
    var priceEntry by remember(airportId) { mutableStateOf<CatalogAirport?>(null) }

    // 机场站点测速：和右上角那两个打开按钮共用同一个网址（优先价目里的注册入口）。
    val siteUrl = priceEntry?.signupUrl?.takeIf { it.isNotBlank() } ?: entry?.url.orEmpty()
    var probeResult by remember(airportId) { mutableStateOf<SiteProbeResult?>(null) }
    var probing by remember(airportId) { mutableStateOf(false) }
    val latestSiteUrl by rememberUpdatedState(siteUrl)
    LaunchedEffect(siteUrl) {
        probeResult = null
        probing = false
    }
    val runProbe: () -> Unit = probe@{
        val target = latestSiteUrl
        if (target.isBlank() || probing) return@probe
        probing = true
        scope.launch {
            val result = platform.probeUrl(target)
            if (latestSiteUrl == target) {
                probeResult = result
                probing = false
            }
        }
    }

    // 评论：与推荐条目、方案详情页同一套。
    var comments by remember(airportId, who) { mutableStateOf<List<PlanComment>>(emptyList()) }
    var commentsLoading by remember(airportId) { mutableStateOf(true) }
    var commentsError by remember(airportId) { mutableStateOf<String?>(null) }
    var reloadKey by remember(airportId) { mutableIntStateOf(0) }
    var order by remember(airportId) { mutableStateOf(CommentOrder.HEARTED) }
    var expandedThreads by remember(airportId) { mutableStateOf(setOf<Long>()) }
    var shownReplies by remember(airportId) { mutableStateOf(mapOf<Long, Int>()) }
    var replyTo by remember(airportId) { mutableStateOf<PlanComment?>(null) }
    var pendingDelete by remember(airportId) { mutableStateOf<PlanComment?>(null) }
    var draft by remember(airportId) { mutableStateOf("") }
    var sending by remember(airportId) { mutableStateOf(false) }
    var submitFailed by remember(airportId) { mutableStateOf(false) }
    var sendError by remember(airportId) { mutableStateOf<String?>(null) }
    var pickerOpen by remember { mutableStateOf(false) }
    var pendingImages by remember(airportId) { mutableStateOf(listOf<String>()) }
    var imageUploading by remember(airportId) { mutableStateOf(false) }

    LaunchedEffect(airportId, who, identityReady) {
        // 手上已经有这一条（列表刚画过 / 盘上那份缓存）就别再为它把整份列表重拉一遍：
        // 详情页要的东西都在列表行里（`detail`、票、评分），评论是另外一趟。以前每次进详情
        // 都 `airports(who)` 拉全量，慢线路下就是"每打开一次先转一圈"。
        if (entry != null) {
            loading = false
            return@LaunchedEffect
        }
        // 身份还没读出来就先不发：那一趟一定会被取消，取消会被记成"没答上"。
        if (!identityReady) return@LaunchedEffect
        loading = true
        loadError = null
        val repo = repository
        if (repo == null) {
            loadError = txtOfflineDetail
        } else {
            val fresh = repo.airports(who)
            if (fresh == null) {
                loadError = repo.lastError ?: txtListFailed
            } else {
                entry = fresh.firstOrNull { it.id == airportId }
            }
        }
        loading = false
    }

    // 价目：按名字对一条，用来补详情里空着的那几格。读不到就只是没有补充，不当错误。
    // 同时盯住目录刷新：load() 在后台拉到新活动后推一次 updates，否则这一页会一直用进页时
    // 拿到的那份旧目录（活动停在旧的那条）。
    val catalogUpdates by AirportCatalog.updates.collectAsState()
    LaunchedEffect(entry?.name, catalogUpdates) {
        val name = entry?.name ?: return@LaunchedEffect
        val wanted = normalizeAirportName(name)
        priceEntry = AirportCatalog.load().entries
            .firstOrNull { normalizeAirportName(it.name) == wanted }
    }

    LaunchedEffect(airportId, who, reloadKey) {
        val repo = repository
        if (repo == null) {
            commentsLoading = false
            commentsError = txtOfflineComments
            return@LaunchedEffect
        }
        commentsLoading = true
        val fresh = repo.airportComments(airportId, who)
        // `airportComments` 失败时给的是空表：要读 lastError 才分得开"没人评论"和"没拉到"。
        if (repo.lastError != null || repo.lastFailureWasNetwork) {
            commentsError = repo.lastError ?: txtCommentsFailed
        } else {
            comments = fresh
            commentsError = null
        }
        commentsLoading = false
    }

    // 这一页正开着：把当前评论数记进收藏更新基线并算看过——从红点进来后红点熄灭。
    LaunchedEffect(airportId, commentsLoading, commentsError, comments.size, airportSaved) {
        if (commentsLoading || commentsError != null || airportSaved != true) return@LaunchedEffect
        val updates = favoriteUpdates ?: return@LaunchedEffect
        updates.see(FavoriteKind.AIRPORT, airportId, appFavoriteVersion(comments.size))
    }

    val vote: (Boolean) -> Unit = { agree ->
        val repo = repository
        val current = entry
        when {
            repo == null -> platform.showMessage(txtOfflineVote)
            // 只有"这一条不在手里"和"上一趟还没回来"才挡：点赞没有结算这回事，
            // 票数再多也照点（它只是"多少人觉得值得看"，不决定上不上架）。
            current == null || busy -> Unit
            else -> {
                // busy 在协程外面置上：同一帧里点两下都会走到这里，第二下会把第一下的标记覆盖掉。
                busy = true
                scope.launch {
                    val fresh = repo.voteAirport(current.id, who, agree)
                    busy = false
                    if (fresh == null) {
                        platform.showMessage(txtVoteFailed.replace("%1\$s", repo.lastError ?: txtCheckNetwork))
                    } else {
                        val updated = current.copy(
                            agrees = fresh.agrees,
                            disagrees = fresh.disagrees,
                            mine = fresh.mine,
                        )
                        entry = updated
                        // 写回列表那一份并让它下一趟重拉：否则返回列表还是旧票数（键见 AirportTabState）。
                        state.publish(updated)
                    }
                }
            }
        }
    }

    val rate: (Int) -> Unit = { stars ->
        val repo = repository
        val current = entry
        when {
            repo == null -> platform.showMessage(txtOfflineRating)
            current == null || busy -> Unit
            else -> {
                busy = true
                scope.launch {
                    val fresh = repo.rateAirport(current.id, who, stars)
                    busy = false
                    if (fresh == null) {
                        platform.showMessage(txtRatingFailed.replace("%1\$s", repo.lastError ?: txtCheckNetwork))
                    } else {
                        val updated = current.copy(
                            stars = fresh.stars,
                            ratingCount = fresh.ratingCount,
                            myStars = fresh.myStars,
                        )
                        entry = updated
                        state.publish(updated)
                    }
                }
            }
        }
    }

    val voteTag: (String) -> Unit = voteTag@{ tag ->
        val repo = repository
        val current = entry
        if (repo == null || current == null || busy) return@voteTag
        busy = true
        scope.launch {
            val fresh = repo.voteAirportTag(current.id, tag, tag !in current.myTags)
            busy = false
            if (fresh == null) {
                platform.showMessage(txtVoteFailed.replace("%1\$s", repo.lastError ?: txtCheckNetwork))
            } else {
                val updated = current.copy(tagVotes = fresh.counts, myTags = fresh.mine)
                entry = updated
                state.publish(updated)
            }
        }
    }

    val subscribe: () -> Unit = subscribe@{
        val current = entry ?: return@subscribe
        if (subscribeUrl.isNotEmpty()) {
            platform.copyToClipboard(subscribeUrl)
            platform.showMessage(txtLinkCopied)
            return@subscribe
        }
        // 不解锁也照样问一次后端：`unlocked` 只是上一次列表的快照，拿旧快照挡人会把刚投过票、
        // 但列表还没刷新的人挡在门外。所以按钮不看它，答案由这一趟的 `unlocked` 决定。
        val repo = repository ?: return@subscribe
        if (busy) return@subscribe
        busy = true
        scope.launch {
            val fresh = repo.airportSubscription(current.id, who)
            busy = false
            when {
                fresh == null -> platform.showMessage(txtLinkFailed.replace("%1\$s", repo.lastError ?: txtCheckNetworkShort))
                fresh.unlocked && fresh.subscribeUrl.isNotBlank() -> {
                    subscribeUrl = fresh.subscribeUrl
                    // 记进列表那一份：返回列表时卡片直接写「复制订阅」，不用再取一趟。
                    state.rememberSubscription(current.id, fresh.subscribeUrl)
                    platform.copyToClipboard(fresh.subscribeUrl)
                    platform.showMessage(txtLinkCopied)
                }
                else -> platform.showMessage(txtVoteFirst)
            }
        }
    }

    val pickImage: () -> Unit = pick@{
        if (imageUploading || pendingImages.size >= 9) return@pick
        val repo = repository ?: return@pick
        scope.launch {
            imageUploading = true
            val bytes = platform.pickImage()
            if (bytes == null) {
                imageUploading = false
                return@launch
            }
            val ready = if (bytes.size <= ImageBed.MAX_BYTES && ImageBed.isWebReadable(bytes)) {
                bytes
            } else {
                withContext(Dispatchers.Default) {
                    platform.compressImage(bytes, ImageBed.MAX_BYTES)
                }
            }
            if (ready == null) {
                imageUploading = false
                platform.showMessage(txtImageUploadFailed)
                return@launch
            }
            val url = repo.uploadCommentImage(ready)
            imageUploading = false
            if (url != null) {
                pendingImages = pendingImages + url
            } else {
                platform.showMessage(txtImageUploadFailed)
            }
        }
    }

    val send: () -> Unit = send@{
        val text = draft.trim()
        val body = buildString {
            append(text)
            if (pendingImages.isNotEmpty()) {
                if (isNotEmpty()) append("\n\n")
                pendingImages.forEachIndexed { index, url ->
                    if (index > 0) append('\n')
                    append("![](").append(url).append(')')
                }
            }
        }.trim()
        // 名字/头像没设完：发送键已经是灰的，这里再挡一次（键盘回车也会走到这儿）。
        if (!setupGate.ready) {
            sendError = setupGate.refusal
            submitFailed = true
            return@send
        }
        if (body.isEmpty() || sending || imageUploading) return@send
        val repo = repository
        if (repo == null) {
            sendError = txtOfflineSend
            submitFailed = true
            return@send
        }
        scope.launch {
            sending = true
            val answered = replyTo
            val id = repo.commentOnAirport(
                airportId = airportId,
                body = body,
                author = authorLabel,
                authorId = who,
                replyTo = answered?.id ?: 0L,
                // 机型与系统：评论行前面那一小列。原来在弹窗里写评论时没带上，于是这一格的评论
                // 全都只有名字和时间，说「这条线路在某某机器上掉线」的时候看不出是哪台机器。
                deviceModel = profile?.displayModel.orEmpty(),
                systemName = profile?.systemLabel().orEmpty(),
            )
            sending = false
            submitFailed = id == null
            sendError = if (id == null) {
                repo.lastError?.let { txtSendFailed.replace("%1\$s", it) } ?: txtSendFailedHint
            } else {
                null
            }
            if (id != null) {
                draft = ""
                pendingImages = emptyList()
                replyTo = null
                // 回复挂在起始评论下面：把那一条拉开，让人立刻看见自己刚发的那句。
                // 键是 `threadKey(comment, index)`，回复的 `replyTo` 就是起始评论的 id。
                answered?.let { reply ->
                    val starter = comments.firstOrNull { it.id == reply.replyTo } ?: reply
                    expandedThreads = expandedThreads + threadKey(starter, 0)
                }
                reloadKey++
            }
        }
    }

    val like: (PlanComment) -> Unit = { comment ->
        if (comment.id > 0L) {
            val wanted = !comment.liked
            comments = comments.updatedComment(comment.id) {
                it.copy(liked = wanted, likes = (it.likes + if (wanted) 1 else -1).coerceAtLeast(0))
            }
            scope.launch {
                val result = repository?.likeComment(comment.id, who, wanted)
                if (result != null) {
                    comments = comments.updatedComment(comment.id) {
                        it.copy(liked = result.liked, likes = result.likes)
                    }
                }
            }
        }
    }

    pendingDelete?.let { comment ->
        CantaDialog(
            onDismissRequest = { pendingDelete = null },
            title = stringResource(Res.string.ad_delete_comment),
            buttons = {
                TextButton(onClick = { pendingDelete = null }) { Text(stringResource(Res.string.recommend_close)) }
                TextButton(onClick = {
                    pendingDelete = null
                    scope.launch {
                        repository?.deleteComment(comment.id, who, token)
                        reloadKey++
                    }
                }) {
                    Text(stringResource(Res.string.delete), color = scheme.error)
                }
            },
        ) {
            Text(
                text = stringResource(Res.string.ad_delete_body, comment.body.take(40)),
                fontSize = 12.sp,
            )
        }
    }

    Scaffold(
        topBar = {
            ScreenTopBar(
                title = entry?.name.orEmpty().ifBlank { stringResource(Res.string.airport_detail_title) },
                onNavigateBack = onNavigateBack,
                actions = {
                    // 收藏 / 取消收藏这个机场：收藏后出现在「我的 → 收藏 → 机场」栏里，
                    // 有新评论时靠收藏更新红点和邮件提醒。
                    if (savedAirports != null) {
                        IconButton(
                            onClick = {
                                val nowSaved = savedAirports.toggleSaved(airportId)
                                airportSaved = nowSaved
                                if (!nowSaved) favoriteUpdates?.forget(FavoriteKind.AIRPORT, airportId)
                                onSavedAirportsChanged()
                            },
                        ) {
                            Icon(
                                imageVector = if (airportSaved) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                contentDescription = stringResource(
                                    if (airportSaved) Res.string.ad_unsave_a11y else Res.string.ad_save_a11y,
                                ),
                                tint = if (airportSaved) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            )
                        }
                    }
                    // 网址就在右上角：想看官网不用先翻到页面底部去找一颗按钮。
                    // 价目里带了注册入口（signupUrl）就优先用它：社区条目的 url 可能是裸官网，
                    // 点进去注册落不到推荐码上；数据库那行被改回去也不影响这里。
                    if (siteUrl.isNotBlank()) {
                        // 应用内 WebView 打开：不跳外部浏览器，不会被系统浏览器/拦截页挡住；
                        // 平台没有内置浏览器（桌面、网页）就回落到系统浏览器。
                        IconButton(onClick = {
                            if (!platform.openInAppBrowser(siteUrl)) platform.openUrl(siteUrl)
                        }) {
                            Icon(
                                imageVector = Icons.Filled.Language,
                                contentDescription = stringResource(Res.string.ad_open_in_app),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                        IconButton(onClick = { platform.openUrl(siteUrl) }) {
                            Icon(
                                imageVector = Icons.Filled.OpenInBrowser,
                                contentDescription = stringResource(Res.string.ad_open_url),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (entry != null) {
                CommentComposer(
                    draft = draft,
                    onDraftChange = { changed ->
                        draft = changed
                        if (submitFailed) submitFailed = false
                    },
                    onSend = send,
                    replyToName = replyTo?.author.orEmpty(),
                    onCancelReply = { replyTo = null },
                    sending = sending,
                    failed = submitFailed,
                    sendLabel = stringResource(Res.string.plan_comment_send),
                    failLabel = sendError ?: txtSendFailedHint,
                    pickerOpen = pickerOpen,
                    onPickerOpenChange = { pickerOpen = it },
                    gateHint = setupGate.prompt,
                    pendingImages = pendingImages,
                    onPickImage = pickImage,
                    onRemoveImage = { url -> pendingImages = pendingImages - url },
                    imageUploading = imageUploading,
                )
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .dismissInputOnTap { pickerOpen = false },
        ) {
            val loaded = entry
            when {
                loading -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = stringResource(Res.string.airport_detail_loading),
                        fontSize = 12.sp,
                        color = scheme.onSurfaceVariant,
                    )
                }

                loaded == null -> Column(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // 列表没拉到、或里面没有这一条：两句话不一样，人才能决定是刷新还是算了。
                    Text(
                        text = loadError ?: stringResource(Res.string.airport_detail_missing),
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    TextButton(onClick = onNavigateBack) {
                        Text(stringResource(Res.string.recommend_detail_back))
                    }
                }

                else -> {
                    val canAct = who.isNotEmpty()
                    val threads = remember(comments, order, focusCommentId) {
                        comments.threads().inOrder(order).withAnchorFirst(focusCommentId)
                    }
                    // 「从评论列表点进来」的落点：滚到锚点那一行并闪两下。
                    val listState = rememberLazyListState()
                    val anchorFlash = rememberCommentAnchorHighlight(
                        listState = listState,
                        threads = threads,
                        anchorId = focusCommentId,
                        expanded = expandedThreads,
                        onExpand = { threadId -> expandedThreads = expandedThreads + threadId },
                    )
                    // 价格到协议：一行一条，缺哪条少哪条，不写"未填"。社区那份填了的优先，
                    // 空着的用价目补上（两份都是"参考"）。在组合里拼好再交给懒列表：
                    // 列表的内容 lambda 不是 @Composable，`stringResource` 只能在 item 里面或这里读。
                    val priced = priceEntry
                    fun filled(communityValue: String, fromCatalog: String?): String =
                        communityValue.ifBlank { fromCatalog.orEmpty() }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        state = listState,
                        contentPadding = PaddingValues(vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        item(key = "hero") {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Box(modifier = Modifier.size(AirportTileSize)) {
                                    AppTile(
                                        mark = loaded.tileMark,
                                        accent = scheme.primary,
                                        size = AirportTileSize,
                                        corner = 10.dp,
                                        icon = priceEntry?.icon?.ifBlank { null },
                                    )
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = loaded.metaLine.ifEmpty { stringResource(Res.string.ad_no_rating) },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = scheme.onSurfaceVariant,
                                    )
                                    if (loaded.author.isNotBlank()) {
                                        // 分享者那一行：有身份号、调用方也接了「去主页」，它就是一个入口——
                                        // 「他还分享过哪几条、信不信得过」是看完一条之后的下一个问题，
                                        // 与方案详情页点上传者是同一个动作。缺一样就只是文字。
                                        val toProfile = onOpenUploader
                                        val sharerId = loaded.authorId
                                        val openable = toProfile != null && sharerId.isNotEmpty()
                                        Text(
                                            text = stringResource(
                                                Res.string.airport_detail_shared_by,
                                                loaded.author,
                                            ),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (openable) scheme.primary else scheme.onSurfaceVariant,
                                            modifier = if (openable) {
                                                Modifier
                                                    .clip(RoundedCornerShape(percent = 50))
                                                    // toProfile 是可空的函数值：这里用 ?.invoke，
                                                    // 而不是指望上面的 openable 替它做智能转换。
                                                    .clickable(role = Role.Button) { toProfile?.invoke(sharerId) }
                                                    .padding(horizontal = 4.dp, vertical = 2.dp)
                                            } else {
                                                Modifier
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        // 上面只留"简单介绍 + 设备限制"：价格 / 流量 / 套餐在同屏下面那两块里。
                        val deviceLimit = filled(loaded.detail.devices, priced?.devices)
                        if (deviceLimit.isNotBlank()) {
                            item(key = "device-limit") {
                                Text(
                                    text = stringResource(Res.string.ad_device_limit, deviceLimit),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = scheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                )
                            }
                        }

                        // 活动：抓到了就画；没抓到整块不出现（不写"暂无活动"）。
                        val promo = priced?.promo
                        if (promo != null) {
                            item(key = "promo") {
                                Column(
                                    modifier = Modifier
                                        .padding(horizontal = 16.dp)
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(scheme.tertiaryContainer.copy(alpha = 0.45f))
                                        .padding(horizontal = 11.dp, vertical = 9.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = stringResource(Res.string.ad_current),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = scheme.onTertiaryContainer,
                                    )
                                    val promoLabel = promo.labelText()
            if (promoLabel.isNotBlank()) {
                                        Text(
                                            text = promoLabel,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            color = scheme.onTertiaryContainer,
                                        )
                                    }
                                    if (promo.note.isNotBlank()) {
                                        Text(
                                            text = promo.note,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = scheme.onTertiaryContainer,
                                        )
                                    }
                                }
                            }
                        }

                        // 参考价目：社区那份 detail 多数是空的，价目那份按名字对上了就整条摆出来，
                        // 标一句"参考"——它来自整理好的目录，不是发帖人填的。
                        val pricedRow = priced
                        if (pricedRow != null) {
                            item(key = "catalog-price") {
                                Column(
                                    modifier = Modifier
                                        .padding(horizontal = 16.dp)
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(FlSurfaceLevel.Page.raised.colorOf(scheme))
                                        .padding(horizontal = 11.dp, vertical = 9.dp),
                                    verticalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = stringResource(Res.string.ad_catalog),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = scheme.primary,
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        // 标签：和列表顶上那排分类同一套口径，扫一眼就知道它属于哪一类。
                                        airportTagsOf(pricedRow).forEach { tag ->
                                            Text(
                                                text = tag,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = scheme.onPrimaryContainer,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(percent = 50))
                                                    .background(scheme.primaryContainer)
                                                    .padding(horizontal = 6.dp, vertical = 1.dp),
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                        }
                                    }
                                    CatalogRow(stringResource(Res.string.ad_amount), "¥${money(pricedRow.price)}")
                                    CatalogRow(stringResource(Res.string.ad_period), pricedRow.periodText())
                                    pricedRow.cnyPerMonth?.let {
            CatalogRow(
                stringResource(Res.string.ad_monthly),
                stringResource(Res.string.ad_monthly_value, "¥${money(it)}"),
            )
        }
                                    CatalogRow(
            stringResource(Res.string.ad_traffic),
            pricedRow.trafficText().ifEmpty { stringResource(Res.string.ad_unmarked) },
        )
                                    CatalogRow(
            stringResource(Res.string.ad_speed),
            pricedRow.speed.ifBlank { stringResource(Res.string.ad_unmarked) },
        )
                                    CatalogRow(
            stringResource(Res.string.ad_devices),
            pricedRow.devices.ifBlank { stringResource(Res.string.ad_unmarked) },
        )
                                    if (pricedRow.signupUrl.isNotBlank()) {
                                        // 运营方的注册入口：带推荐码的完整链接，点开就是注册页。
                                        // 这一格不来自抓取（见 CatalogAirport.signupUrl），只在目录条目里写。
                                        Text(
                                            text = stringResource(Res.string.ad_signup_entry),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = scheme.primary,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(percent = 50))
                                                .background(scheme.primary.copy(alpha = 0.10f))
                                                .clickable(role = Role.Button) {
                                                    platform.openUrl(pricedRow.signupUrl)
                                                }
                                                .padding(horizontal = 10.dp, vertical = 4.dp),
                                        )
                                    }
                                }
                            }
                        }

                        // 套餐明细：这一家有几档、各多少钱。数据来自逐页抓取的套餐表，
                        // 没抓过的那几家这里是空表，页面只显示上面那几格。
                        if (pricedRow != null && pricedRow.plans.isNotEmpty()) {
                            item(key = "catalog-plans") {
                                Column(
                                    modifier = Modifier
                                        .padding(horizontal = 16.dp)
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(FlSurfaceLevel.Page.raised.colorOf(scheme))
                                        .padding(horizontal = 11.dp, vertical = 9.dp),
                                    verticalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Text(
                                        text = stringResource(Res.string.ad_plans_n, pricedRow.plans.size),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = scheme.primary,
                                    )
                                    pricedRow.plans.forEach { plan ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.Top,
                                        ) {
                                            Text(
                                                text = plan.name.ifBlank { stringResource(Res.string.ad_plan_fallback) },
                                                style = MaterialTheme.typography.labelSmall,
                                                color = scheme.onSurface,
                                                modifier = Modifier.weight(1f),
                                            )
                                            Text(
                                                text = plan.lineText(),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = scheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (loaded.summary.isNotBlank() || loaded.detail.note.isNotBlank()) {
                            item(key = "intro") {
                                Column(
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = stringResource(Res.string.airport_detail_intro),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = scheme.primary,
                                    )
                                    if (loaded.summary.isNotBlank()) {
                                        // 介绍里常贴着官网、邀请页、汇率说明那种带地址的原文：与应用详情页
                                        // 的描述同一套排版（[UrlText]），地址可以点，别的字照常换行。
                                        UrlText(
                                            text = loaded.summary,
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                    }
                                    if (loaded.detail.note.isNotBlank()) {
                                        // 整页自己会滚，所以这里不再做"展开全文"：那一段本来就该读完。
                                        UrlText(
                                            text = loaded.detail.note,
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                    }
                                }
                            }
                        }

                        item(key = "actions") {
                            Column(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = stringResource(Res.string.airport_detail_worth),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = scheme.primary,
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    // 点赞，不是"投票决定上不上架"：认同一票就是赞，没有过线就结束这回事，
                                    // 所以两个按钮一直在，票数只说明多少人觉得这家值得看。
                                    AirportVotePill(
                                        label = stringResource(Res.string.ad_up),
                                        up = true,
                                        count = loaded.agrees,
                                        selected = loaded.mine == true,
                                        color = AirportAgree,
                                        enabled = canAct && !busy,
                                        onClick = { vote(true) },
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    AirportVotePill(
                                        label = stringResource(Res.string.ad_down),
                                        up = false,
                                        count = loaded.disagrees,
                                        selected = loaded.mine == false,
                                        color = AirportDisagree,
                                        enabled = canAct && !busy,
                                        onClick = { vote(false) },
                                    )
                                    Spacer(modifier = Modifier.weight(1f))
                                    if (!canAct) {
                                        Text(
                                            text = stringResource(Res.string.ad_no_identity),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = scheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                Text(
                                    text = stringResource(Res.string.ad_agrees, loaded.agrees, loaded.disagrees),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = scheme.onSurfaceVariant,
                                )
                                val vpnKnown = platform.supportsVpnDetection()
                                val vpnActive = vpnKnown && platform.isVpnActive()
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    StarRow(
                                        myStars = loaded.myStars,
                                        enabled = canAct && !busy,
                                        onRate = rate,
                                    )
                                    if (loaded.ratingCount > 0) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = stringResource(Res.string.ad_ratings, loaded.starsText, loaded.ratingCount),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = scheme.onSurfaceVariant,
                                        )
                                    }
                                    Spacer(modifier = Modifier.weight(1f))
                                    if (siteUrl.isNotBlank()) {
                                        val failed = probeResult?.let { result ->
                                            result.reason != SiteProbeReason.OK &&
                                                result.reason != SiteProbeReason.UNSUPPORTED &&
                                                result.reason != SiteProbeReason.INVALID_URL
                                        } == true
                                        SiteProbeChip(
                                            label = probeChipLabel(probeResult, probing, vpnKnown, vpnActive),
                                            success = probeResult?.reachable == true,
                                            failure = failed,
                                            enabled = !probing,
                                            onClick = runProbe,
                                        )
                                    }
                                }
                                val failedProbe = probeResult?.takeIf { result ->
                                    !result.reachable &&
                                        result.reason != SiteProbeReason.UNSUPPORTED &&
                                        result.reason != SiteProbeReason.INVALID_URL
                                }
                                if (failedProbe != null) {
                                    Text(
                                        text = probeFailureText(failedProbe, vpnKnown, vpnActive),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (failedProbe.reason == SiteProbeReason.HTTP_ERROR) {
                                            scheme.onSurfaceVariant
                                        } else {
                                            scheme.error
                                        },
                                    )
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    AirportTags.forEach { tag ->
                                        val selected = tag.key in loaded.myTags
                                        val count = loaded.tagVotes[tag.key] ?: 0
                                        Text(
                                            text = if (count > 0) {
                                                "${stringResource(tag.labelRes)} $count"
                                            } else {
                                                stringResource(tag.labelRes)
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(percent = 50))
                                                .background(
                                                    if (selected) scheme.primary else FlSurfaceLevel.Page.raised.colorOf(scheme),
                                                )
                                                .clickable(
                                                    enabled = canAct && !busy,
                                                    role = Role.Button,
                                                ) { voteTag(tag.key) }
                                                .padding(horizontal = 10.dp, vertical = 4.dp),
                                        )
                                    }
                                }
                                if (loaded.hasSubscription) {
                                    if (subscribeUrl.isNotEmpty()) {
                                        Text(
                                            text = subscribeUrl,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = scheme.onSurfaceVariant,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(FlSurfaceLevel.Page.raised.colorOf(scheme))
                                                .padding(horizontal = 8.dp, vertical = 6.dp),
                                        )
                                    }
                                    // 能不能取到由后端按身份现算（`AirportSubscription.unlocked`），
                                    // 页面不拿列表里那份旧快照挡人：有身份、又不在忙就能点，
                                    // 没解锁的那次点击会回一句"先投一票或打个星"。
                                    val canFetch = canAct && !busy
                                    Text(
                                        text = stringResource(
                                            if (subscribeUrl.isNotEmpty()) {
                                                Res.string.airport_detail_subscribe_copy
                                            } else {
                                                Res.string.airport_detail_subscribe_get
                                            },
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (canFetch) scheme.primary else scheme.onSurfaceVariant,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(percent = 50))
                                            .background(
                                                if (canFetch) {
                                                    scheme.primary.copy(alpha = 0.10f)
                                                } else {
                                                    FlSurfaceLevel.Page.raised.colorOf(scheme)
                                                },
                                            )
                                            .clickable(
                                                enabled = canFetch,
                                                role = Role.Button,
                                                onClick = subscribe,
                                            )
                                            .padding(horizontal = 10.dp, vertical = 4.dp),
                                    )
                                }
                                // 这句话以前只在"这有条订阅链接"时出现，于是"这家没贴订阅"看起来像
                                // 页面忘了画按钮。它回答的是"为什么这里没有取订阅的入口"，所以对
                                // 每一条都说一遍。
                                Text(
                                    text = stringResource(Res.string.airport_detail_subscribe_note),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = scheme.onSurfaceVariant,
                                )
                            }
                        }

                        // 评论头：条数与排序开关同一行。
                        item(key = "comment-head") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                                    .padding(top = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = stringResource(Res.string.comment_section_title),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = scheme.primary,
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = comments.size.toString(),
                                    fontSize = 11.sp,
                                    color = scheme.onSurfaceVariant,
                                )
                                Spacer(modifier = Modifier.weight(1f))
                                if (commentsLoading) {
                                    Text(
                                        text = stringResource(Res.string.ad_reading),
                                        fontSize = 11.sp,
                                        color = scheme.onSurfaceVariant,
                                    )
                                } else if (comments.isNotEmpty()) {
                                    CommentOrderRow(
                                        order = order,
                                        onOrderChange = { order = it },
                                        inline = true,
                                    )
                                }
                            }
                        }

                        if (!commentsLoading && comments.isEmpty()) {
                            item(key = "comment-empty") {
                                Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                                    Text(
                                        text = stringResource(Res.string.airport_comment_empty),
                                        fontSize = 11.sp,
                                        color = scheme.onSurfaceVariant,
                                    )
                                    commentsError?.let { reason ->
                                        Text(
                                            text = stringResource(Res.string.ad_comments_backend, reason ?: ""),
                                            fontSize = 10.sp,
                                            color = scheme.error,
                                            modifier = Modifier.padding(top = 3.dp),
                                        )
                                    }
                                }
                            }
                        }

                        commentThreads(
                            threads = threads,
                            me = who,
                            // 分享者自己的那几条回复带红色的「作者」徽章：与方案详情页同一套判据
                            // （先认身份号，老评论没有号时退回名字）。
                            authorId = loaded.authorId,
                            authorName = loaded.author,
                            onReply = { comment ->
                                replyTo = comment
                                submitFailed = false
                            },
                            onDelete = { comment -> pendingDelete = comment },
                            expanded = expandedThreads,
                            shownReplies = shownReplies,
                            onShowMoreReplies = { threadId ->
                                shownReplies = shownReplies + (
                                    threadId to ((shownReplies[threadId] ?: FIRST_REPLY_BATCH) + NEXT_REPLY_BATCH)
                                    )
                            },
                            onToggleThread = { threadId ->
                                if (threadId in expandedThreads) shownReplies = shownReplies - threadId
                                expandedThreads = if (threadId in expandedThreads) {
                                    expandedThreads - threadId
                                } else {
                                    expandedThreads + threadId
                                }
                            },
                            onLike = like,
                            // 这一格按机场 id + 查看者分格：首帧网络还没到，先垫上一次那批。
                            cacheKind = COMMENT_KIND_AIRPORT,
                            cacheTarget = airportId.toString(),
                            cacheViewer = who,
                            cacheToken = token,
                            loading = commentsLoading,
                            // 从评论列表点进来的那一条：位置由 rememberCommentAnchorHighlight 滚过去，
                            // 亮度交给它闪两下。
                            highlightId = focusCommentId,
                            highlight = anchorFlash,
                            onOpenProfile = { comment ->
                                val owner = comment.authorId.ifBlank {
                                    comment.author.trim().removePrefix("#")
                                        .takeIf { it.isNotEmpty() && it.all(Char::isDigit) }
                                        .orEmpty()
                                }
                                if (owner.isNotEmpty()) onOpenProfile?.invoke(owner)
                            },
                        )
                    }
                }
            }
        }
    }
}

/** 「参考价目」那一块里的一行：左边名字，右边值（与上面参数格同一副样子）。 */
@Composable
private fun CatalogRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(FieldLabelWidth),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * 从价目算出来的分类标签：与列表顶上那排分类（超便宜 / 大流量 / 年付 / 按量）同一套口径，
 * 详情页据此说明"这条为什么会被归到那一类"。没有价目就是空表。
 */
@Composable
internal fun airportTagsOf(entry: CatalogAirport): List<String> = buildList {
    val perMonth = entry.cnyPerMonth
    if (perMonth != null && perMonth <= 5.0) add(stringResource(Res.string.ad_tag_cheap))
    if ((entry.trafficGb ?: 0) >= 1000) add(stringResource(Res.string.ad_tag_big))
    when (entry.period) {
        "year" -> add(stringResource(Res.string.ad_tag_yearly))
        "once" -> add(stringResource(Res.string.ad_tag_metered))
        "quarter", "half" -> add(stringResource(Res.string.ad_tag_long))
    }
}

/** 评分行右侧的实测延迟胶囊：点了就发起一次真实连接，显示 ms / 直连不通 / 站点错误。 */
@Composable
private fun SiteProbeChip(
    label: String,
    success: Boolean,
    failure: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val background = when {
        failure -> scheme.error.copy(alpha = 0.12f)
        success -> scheme.primary.copy(alpha = 0.12f)
        else -> FlSurfaceLevel.Page.raised.colorOf(scheme)
    }
    val foreground = when {
        failure -> scheme.error
        success -> scheme.primary
        else -> scheme.onSurfaceVariant
    }
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        color = foreground,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(background)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

private fun probeChipLabel(
    result: SiteProbeResult?,
    probing: Boolean,
    vpnKnown: Boolean,
    vpnActive: Boolean,
): String = when {
    probing -> "测速中"
    result == null -> "测速"
    result.reason == SiteProbeReason.UNSUPPORTED -> "测速不可用"
    result.reachable -> "HTTP ${result.httpStatus} · ${result.latencyMs}ms"
    result.reason == SiteProbeReason.HTTP_ERROR -> "HTTP ${result.httpStatus}"
    result.reason == SiteProbeReason.INVALID_URL -> "无网址"
    !vpnKnown -> "不通"
    !vpnActive -> "直连不通"
    else -> "不通"
}

private fun probeFailureText(
    result: SiteProbeResult,
    vpnKnown: Boolean,
    vpnActive: Boolean,
): String = when {
    result.reason == SiteProbeReason.HTTP_ERROR ->
        "站点有响应，但返回 HTTP ${result.httpStatus}：多半是对方站点或拦截的问题"
    result.reason == SiteProbeReason.TLS -> if (!vpnActive) {
        "直连 HTTPS 连接失败：该机场可能需要通过 VPN 打开，请先开启 VPN 再试"
    } else {
        "已连接 VPN 仍 HTTPS 握手失败：可能是站点证书或配置问题"
    }
    !vpnKnown -> "测速失败：站点打不开，请检查本机网络，或开启 VPN 后再试"
    !vpnActive -> "直连不通：该机场需要通过 VPN 打开（请先开启 VPN 再试）"
    else -> "已连接 VPN 仍打不开：可能是机场掉线、当前节点不通或站点拦截"
}
