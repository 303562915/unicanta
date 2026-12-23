package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.data.app.AppBadgeInfo
import io.github.samolego.canta.data.community.LevelBallotChoices
import io.github.samolego.canta.data.community.LevelBallotDimensions
import io.github.samolego.canta.data.community.LevelBallotEntry
import io.github.samolego.canta.data.community.LevelBallots
import io.github.samolego.canta.data.community.LevelFix
import io.github.samolego.canta.data.community.LevelFixRepository
import io.github.samolego.canta.data.community.LevelFixResult
import io.github.samolego.canta.data.community.StampSummary
import io.github.samolego.canta.data.community.Stamps
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.lf_anon
import io.github.samolego.canta.generated.resources.lf_crime
import io.github.samolego.canta.generated.resources.lf_dim_impact
import io.github.samolego.canta.generated.resources.lf_dim_level
import io.github.samolego.canta.generated.resources.lf_dim_system
import io.github.samolego.canta.generated.resources.lf_entry_label
import io.github.samolego.canta.generated.resources.lf_fix_applied_at
import io.github.samolego.canta.generated.resources.lf_fix_history_empty
import io.github.samolego.canta.generated.resources.lf_fix_history_rule
import io.github.samolego.canta.generated.resources.lf_fix_history_votes
import io.github.samolego.canta.generated.resources.lf_history
import io.github.samolego.canta.generated.resources.lf_history_empty
import io.github.samolego.canta.generated.resources.lf_layout_toggle
import io.github.samolego.canta.generated.resources.lf_listed_as
import io.github.samolego.canta.generated.resources.lf_load_failed
import io.github.samolego.canta.generated.resources.lf_my_pick
import io.github.samolego.canta.generated.resources.lf_no
import io.github.samolego.canta.generated.resources.lf_no_identity
import io.github.samolego.canta.generated.resources.lf_no_one
import io.github.samolego.canta.generated.resources.lf_no_reason
import io.github.samolego.canta.generated.resources.lf_not_in_list
import io.github.samolego.canta.generated.resources.lf_not_recorded
import io.github.samolego.canta.generated.resources.lf_opt_advanced
import io.github.samolego.canta.generated.resources.lf_opt_bootloop
import io.github.samolego.canta.generated.resources.lf_opt_breaks
import io.github.samolego.canta.generated.resources.lf_opt_expert
import io.github.samolego.canta.generated.resources.lf_opt_no
import io.github.samolego.canta.generated.resources.lf_opt_recommended
import io.github.samolego.canta.generated.resources.lf_opt_unknown
import io.github.samolego.canta.generated.resources.lf_opt_unsafe
import io.github.samolego.canta.generated.resources.lf_opt_yes
import io.github.samolego.canta.generated.resources.lf_optional
import io.github.samolego.canta.generated.resources.lf_pick_level_first
import io.github.samolego.canta.generated.resources.lf_proposal_votes
import io.github.samolego.canta.generated.resources.lf_proposals
import io.github.samolego.canta.generated.resources.lf_proposals_empty
import io.github.samolego.canta.generated.resources.lf_propose
import io.github.samolego.canta.generated.resources.lf_propose_need_level
import io.github.samolego.canta.generated.resources.lf_propose_saved
import io.github.samolego.canta.generated.resources.lf_propose_submit
import io.github.samolego.canta.generated.resources.lf_reason_empty
import io.github.samolego.canta.generated.resources.lf_reason_failed
import io.github.samolego.canta.generated.resources.lf_reason_label
import io.github.samolego.canta.generated.resources.lf_reason_submitted
import io.github.samolego.canta.generated.resources.lf_recording
import io.github.samolego.canta.generated.resources.lf_refresh
import io.github.samolego.canta.generated.resources.lf_refresh_failed
import io.github.samolego.canta.generated.resources.lf_rule
import io.github.samolego.canta.generated.resources.lf_stamp
import io.github.samolego.canta.generated.resources.lf_stamp_already
import io.github.samolego.canta.generated.resources.lf_stamp_rule
import io.github.samolego.canta.generated.resources.lf_stamp_saved
import io.github.samolego.canta.generated.resources.lf_stamped
import io.github.samolego.canta.generated.resources.lf_submit_reason
import io.github.samolego.canta.generated.resources.lf_title
import io.github.samolego.canta.generated.resources.lf_unknown
import io.github.samolego.canta.generated.resources.lf_unknown_no_reason
import io.github.samolego.canta.generated.resources.lf_unknown_saved
import io.github.samolego.canta.generated.resources.lf_vote
import io.github.samolego.canta.generated.resources.lf_vote_history
import io.github.samolego.canta.generated.resources.lf_vote_passed
import io.github.samolego.canta.generated.resources.lf_vote_saved
import io.github.samolego.canta.generated.resources.lf_votes_n
import io.github.samolego.canta.generated.resources.lf_votes_suffix
import io.github.samolego.canta.generated.resources.lf_yes
import io.github.samolego.canta.ui.component.AppBadge
import io.github.samolego.canta.ui.component.BadgeImpact
import io.github.samolego.canta.ui.component.BadgeImpactTag
import io.github.samolego.canta.ui.component.BadgeImpactTags
import io.github.samolego.canta.ui.component.DisabledBadge
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.ui.component.StampChip
import io.github.samolego.canta.ui.component.StampInk
import io.github.samolego.canta.ui.component.SystemBadge
import io.github.samolego.canta.ui.component.badgeRiskSummary
import io.github.samolego.canta.ui.component.relativeStampText
import io.github.samolego.canta.ui.fl.FlBarButton
import io.github.samolego.canta.ui.fl.FlGlyphIcon
import io.github.samolego.canta.ui.fl.FlGlyphs
import io.github.samolego.canta.ui.fl.FlSurfaceLevel
import io.github.samolego.canta.ui.fl.FlText
import io.github.samolego.canta.ui.fl.FlTopBarCompactHeight
import io.github.samolego.canta.ui.fl.colorOf
import io.github.samolego.canta.util.IdentitySetup
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * 「这个包该被标成什么级别」：投票页、投票历史、真正通过的修正历史。
 *
 * 三个维度（级别 / 后果 / 系统应用）各自独立计票，都是至少 10 张有效票、最高选项占
 * 已决票 80%；「不知道」不进分母，也不参与结算。印章是独立的一组票、独立一张表，不并进
 * 前三组，也不参与它们的百分比。
 *
 * 与「描述修正」是同一套做法，但这一页多一句必须说清楚的话：票够了**不等于**马上生效——通过的
 * 那几条要由工作流合并进仓库里的 `level_fixes.json`，手机下一次核对（一周内）才看到新级别。
 * 所以这里的「已通过」写的是「已通过，等待合并下发」，不假装已经生效。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LevelFixScreen(
    packageName: String,
    appName: String,
    /** 名单现在给的级别；null = 这个包不在名单里，页面只能说"没有可改的"。 */
    publishedBadge: AppBadgeInfo?,
    /**
     * 是不是系统预装应用。列表上这枚**一定会画**（是不是系统包直接决定"删了会不会动到系统"），
     * 这一页照同一套画法，不把它并进别的标签里省掉。
     */
    systemApp: Boolean = false,
    /** 已停用：与 [systemApp] 同时成立就两枚都画，与 [AppTile] 一致，不二选一。 */
    disabled: Boolean = false,
    repository: LevelFixRepository,
    /** 本机签名用的显示名。 */
    author: String = "",
    /** 本机身份号：「我提的」「一人一票」都按它算。 */
    authorId: String = "",
    /** 名字与头像设过了没有：没设过这一页只能看和投票，提不了新修正（见 [IdentitySetup]）。 */
    setupGate: IdentitySetup = IdentitySetup.UNSET,
    onNavigateBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    // 下面这些提示在回调 / 协程里赋值，那里读不了 stringResource，先在这里取好。
    val txtLoadFailed = stringResource(Res.string.lf_load_failed)
    val txtNoIdentity = stringResource(Res.string.lf_no_identity)
    val txtUnknownSaved = stringResource(Res.string.lf_unknown_saved)
    val txtVoteSaved = stringResource(Res.string.lf_vote_saved)
    val txtNotRecorded = stringResource(Res.string.lf_not_recorded)
    val txtStampAlready = stringResource(Res.string.lf_stamp_already)
    val txtStampSaved = stringResource(Res.string.lf_stamp_saved)
    val txtPickLevel = stringResource(Res.string.lf_pick_level_first)
    val txtUnknownNoReason = stringResource(Res.string.lf_unknown_no_reason)
    val txtReasonEmpty = stringResource(Res.string.lf_reason_empty)
    val txtReasonSubmitted = stringResource(Res.string.lf_reason_submitted)
    val txtReasonFailed = stringResource(Res.string.lf_reason_failed)
    val txtProposeSaved = stringResource(Res.string.lf_propose_saved)
    val txtProposeNeedLevel = stringResource(Res.string.lf_propose_need_level)

    val scheme = MaterialTheme.colorScheme
    var page by remember(packageName) { mutableStateOf(LevelFixPage.VOTE) }
    var singleColumn by remember(packageName) { mutableStateOf(false) }
    var ballots by remember(packageName) { mutableStateOf<LevelBallots?>(null) }
    // 印章那一路：与三组投票分开一趟（后端也是两张表），失败不影响上面三组正常画。
    var stamps by remember(packageName) { mutableStateOf<StampSummary?>(null) }
    var history by remember(packageName) { mutableStateOf<List<LevelBallotEntry>>(emptyList()) }
    // 「提案」（`level_fixes`：谁提过什么）。先用手上那份缓存画，进页面再真去拿一次。
    var proposals by remember(packageName) {
        mutableStateOf(repository.cachedLevelFixes(packageName))
    }
    // 自己提交的那一条：档位 + 依据。与上面三组投票的 `note` 分开 —— 那两个框是两件事
    // （那个是给级别那一票挂依据，这个是一条独立的提案）。
    var proposalLevel by remember(packageName) { mutableStateOf("") }
    var proposalNote by remember { mutableStateOf("") }
    var proposalNotice by remember { mutableStateOf<String?>(null) }
    var proposalNoticeError by remember { mutableStateOf(false) }
    var loading by remember(packageName) { mutableStateOf(true) }
    var reloads by remember { mutableIntStateOf(0) }
    var note by remember { mutableStateOf("") }
    var votingBallot by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    // 提示是「出错」还是「成功」：文案已经走资源，不能再靠前缀判断。
    var noticeError by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(packageName, authorId, reloads) {
        // 两个请求一起发：一个给三组的票数与"我投了什么"，一个给「投票历史」里的人和依据。
        val freshBallots = repository.ballots(packageName, authorId)
        if (freshBallots == null) {
            loadError = txtLoadFailed
        } else {
            ballots = freshBallots
            loadError = null
        }
        history = repository.history(packageName) ?: history
        // 印章这一路失败就保持上一次的样子（没投过就是全 0）：它只是标签，不该把整页拖成"没拉到"。
        stamps = repository.stamps(packageName, authorId) ?: stamps
        // 提案那一趟：读不到就保留手上那份（缓存 / 刚提交后补上的那条），不把整页判成失败。
        // 「刚提交完立刻读回来」这件事不能只靠这一趟 —— 见 [mergeOwnProposal]。
        repository.fixes(packageName, authorId)?.let { fresh ->
            proposals = mergeOwnProposal(fresh, proposals, authorId)
            repository.remember(packageName, proposals)
        }
        loading = false
    }

    // 门槛由后端给（同一个包统一），这里只用来把"还差多少"说清楚。
    val needed = ballots?.needed ?: LevelFix.VOTES_NEEDED
    val shareNeeded = ballots?.shareNeeded ?: LevelFix.SHARE_NEEDED

    fun pick(dimension: String, choice: String) {
        if (votingBallot) return
        // 名字/头像没设完：这一页只能看，投不了（见 [IdentitySetup]）。
        if (!setupGate.ready) {
            notice = setupGate.refusal
            return
        }
        if (authorId.isEmpty()) {
            notice = txtNoIdentity
            return
        }
        votingBallot = true
        notice = null
        scope.launch {
            // 级别那一票顺手带上下面的"依据"（选填）；后果与系统应用不带，「不知道」也不带。
            val result = repository.voteBallot(
                packageName = packageName,
                dimension = dimension,
                choice = choice,
                note = if (dimension == LevelBallotDimensions.LEVEL &&
                    choice != LevelBallotChoices.UNKNOWN
                ) {
                    note.trim()
                } else {
                    ""
                },
                voter = authorId,
                // 显示名只为历史里认得出是谁；没有名字就写"匿名"。
                name = author,
            )
            when (result) {
                is LevelFixResult.Ok -> {
                    ballots = result.value
                    if (dimension == LevelBallotDimensions.LEVEL) {
                        // 「不知道」不是一档，别再说"记下你选的一档"——那句话只对真实档位成立。
                        notice = if (choice == LevelBallotChoices.UNKNOWN) {
                            txtUnknownSaved
                        } else {
                            txtVoteSaved
                        }
                    }
                    // 三组都要刷新历史：这一票刚进去，历史里该多一行（或那一行改了选项）。
                    reloads++
                }
                // 原因原样显示：网络没通 / 后端拒绝的原话 / 选项不合法，必须是不同的字。
                is LevelFixResult.Failed -> {
                    notice = txtNotRecorded.replace("%1\$s", result.reason)
                    noticeError = true
                }
            }
            votingBallot = false
        }
    }

    /**
     * 盖一枚章。一人一包一枚：点另一枚就是改票，不是两枚一起挂着。
     *
     * 与三组投票同一套身份门槛与报错口径（没设名字/头像就投不了、失败原因原样显示）。
     */
    fun pickStamp(title: String) {
        if (votingBallot) return
        if (!setupGate.ready) {
            notice = setupGate.refusal
            return
        }
        if (authorId.isEmpty()) {
            notice = txtNoIdentity
            return
        }
        votingBallot = true
        notice = null
        scope.launch {
            when (val result = repository.voteStamp(packageName, title, authorId, author)) {
                is LevelFixResult.Ok -> {
                    stamps = result.value
                    notice = if (result.value.applied == title) {
                        txtStampAlready.replace("%1\$s", title)
                    } else {
                        txtStampSaved.replace("%1\$s", title).replace("%2\$d", result.value.needed.toString())
                    }
                }
                is LevelFixResult.Failed -> {
                    notice = txtNotRecorded.replace("%1\$s", result.reason)
                    noticeError = true
                }
            }
            votingBallot = false
        }
    }

    /**
     * 只把「依据」写进已经投过的那一票。
     *
     * 选项点是即投，但依据是一段文字：写完了要重新提交同一票，后端才会更新 note
     * （`level_fix_ballot_vote_v2` 对同一身份同一维度是 upsert）。还没选级别就没有可挂的地方。
     */
    fun submitNote() {
        if (votingBallot) return
        val level = ballots?.mineOf(LevelBallotDimensions.LEVEL)
        if (level == null) {
            notice = txtPickLevel
            noticeError = true
            return
        }
        if (level == LevelBallotChoices.UNKNOWN) {
            notice = txtUnknownNoReason
            noticeError = true
            return
        }
        if (note.isBlank()) {
            notice = txtReasonEmpty
            noticeError = true
            return
        }
        if (!setupGate.ready) {
            notice = setupGate.refusal
            return
        }
        votingBallot = true
        notice = null
        scope.launch {
            when (val result = repository.voteBallot(
                packageName = packageName,
                dimension = LevelBallotDimensions.LEVEL,
                choice = level,
                note = note.trim(),
                voter = authorId,
                name = author,
            )) {
                is LevelFixResult.Ok -> {
                    ballots = result.value
                    notice = txtReasonSubmitted
                    noticeError = false
                    // 历史里那条记录现在带着依据，重新拉一趟让它显示出来。
                    reloads++
                }
                is LevelFixResult.Failed -> {
                    notice = txtReasonFailed.replace("%1\$s", result.reason)
                    noticeError = true
                }
            }
            votingBallot = false
        }
    }

    /**
     * 提交一条**自己的提案**（`level_fix_add` / 边缘 `POST /api/v1/level-fixes`）。
     *
     * 与上面三组的 `pick(dimension, choice)` 是两件事：那三票进 `level_fix_ballots`（算百分比、够票
     * 就直接结算），这一条进 `level_fixes`（一条带署名与依据的提案记录，显示在下面的「提案」里）。
     * 以前 `LevelFixRepository.propose` 在整仓没有一个调用点 —— 也就是这件功能用户点不到。
     *
     * 身份门槛照 [pick] / [pickStamp]：名字与头像没设完就提不了（后端按 token 认人，署名只是展示）。
     */
    fun submitProposal() {
        if (votingBallot) return
        if (!setupGate.ready) {
            proposalNotice = setupGate.refusal
            proposalNoticeError = true
            return
        }
        if (authorId.isEmpty()) {
            proposalNotice = txtNoIdentity
            proposalNoticeError = true
            return
        }
        val level = proposalLevel
        if (level.isEmpty()) {
            proposalNotice = txtProposeNeedLevel
            proposalNoticeError = true
            return
        }
        votingBallot = true
        proposalNotice = null
        scope.launch {
            when (val result = repository.propose(
                packageName = packageName,
                removal = level,
                note = proposalNote.trim(),
                author = author,
                authorId = authorId,
            )) {
                is LevelFixResult.Ok -> {
                    // 先本地补上这一条，再重新读一遍（`reloads++`）：读回来的那一趟可能还是边缘缓存里
                    // 几分钟前那份，用户不该看到「提交了但列表没变」。同一个人同一个包，后端是**改写**
                    // 那条悬空提案而不是新增，所以这里也把旧的悬空那条换掉，不留两条。
                    val submitted = LevelFix(
                        id = result.value,
                        removal = level,
                        author = author,
                        authorId = authorId,
                        agrees = 0,
                        disagrees = 0,
                        mine = true,
                        applied = false,
                        superseded = false,
                        needed = needed,
                        shareNeeded = shareNeeded,
                    )
                    proposals = listOf(submitted) + proposals.filter {
                        it.id != submitted.id && !(it.authorId == authorId && !it.applied)
                    }
                    repository.remember(packageName, proposals)
                    proposalNote = ""
                    proposalNotice = txtProposeSaved
                    proposalNoticeError = false
                    reloads++
                }
                // 原因原样显示：档位不合法 / 被限速 / 网络没通，必须是不同的字。
                is LevelFixResult.Failed -> {
                    proposalNotice = txtNotRecorded.replace("%1\$s", result.reason)
                    proposalNoticeError = true
                }
            }
            votingBallot = false
        }
    }

    val pendingProposals = proposals.filter { !it.applied && !it.superseded }
    val acceptedFixes = proposals.filter { it.applied }

    Scaffold(
        topBar = {
            ScreenTopBar(
                onNavigateBack = onNavigateBack,
                title = stringResource(Res.string.lf_title),
                // 这一页第一张卡就是"这包现在什么级别"，顶栏用紧凑高度，卡片紧贴其下：
                // 原来 72dp 顶栏 + 6dp 留白，看起来像内容飘在半空。
                height = FlTopBarCompactHeight,
                actions = {
                    if (page == LevelFixPage.VOTE) {
                        FlBarButton(
                            glyph = if (singleColumn) FlGlyphs.grid2x2 else FlGlyphs.appsList,
                            contentDescription = stringResource(Res.string.lf_layout_toggle),
                            onClick = { singleColumn = !singleColumn },
                            iconSize = 20.dp,
                            filled = false,
                        )
                    }
                    FlBarButton(
                        glyph = FlGlyphs.refresh,
                        contentDescription = stringResource(Res.string.lf_refresh),
                        onClick = { reloads++ },
                        iconSize = 20.dp,
                        filled = false,
                    )
                },
            )
        },
        bottomBar = {
            LevelFixDock(
                selected = page,
                onSelect = { page = it },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 2.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Card {
                    Row(verticalAlignment = Alignment.Top) {
                        Text(
                            text = appName,
                            style = FlText.footnote.copy(fontWeight = FlText.emphasized),
                            color = scheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(
                            horizontalAlignment = Alignment.End,
                            modifier = Modifier.weight(1.15f),
                        ) {
                            Text(
                                text = stringResource(Res.string.lf_listed_as),
                                style = FlText.caption2,
                                color = scheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(4.dp))
                            if (publishedBadge != null) {
                                // 档位徽标与两枚后果标记（会破坏功能 / 可能卡在开机）同排、同一种形状：
                                // 它们说的是同一件事（这一档有多危险），分开摆会像两类信息。
                                // 用 FlowRow 是因为小屏一行装不下"徽标 + 名称 + 两枚标记 + 系统/停用"。
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    AppBadge(publishedBadge)
                                    Text(
                                        text = stringResource(publishedBadge.nameRes),
                                        style = FlText.caption1,
                                        color = scheme.onSurface,
                                        modifier = Modifier.padding(horizontal = 2.dp),
                                    )
                                    BadgeImpactTags(publishedBadge)
                                    // 照列表 [AppTile] 原来的画法：系统应用这一枚**必画**（是不是系统包，
                                    // 直接决定"删了会不会动到系统"），已停用再叠一枚。
                                    if (systemApp) SystemBadge()
                                    if (disabled) DisabledBadge()
                                }
                                // 名单现在这一档意味着什么，就写在档位名后面：读的人第一件事是
                                // 「这个包现在标成推荐卸载，那我删了会不会出事」。
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = badgeRiskSummary(publishedBadge),
                                    style = FlText.caption2.copy(fontWeight = FlText.emphasized),
                                    color = scheme.onSurfaceVariant,
                                    textAlign = TextAlign.End,
                                )
                            } else {
                                Text(
                                    text = stringResource(Res.string.lf_not_in_list),
                                    style = FlText.caption2,
                                    color = scheme.onSurfaceVariant,
                                    textAlign = TextAlign.End,
                                )
                            }
                        }
                    }
                }
            }

            when (page) {
                LevelFixPage.VOTE -> {
                    if (publishedBadge != null) {
                        item {
                            Card {
                                Text(
                                    text = if (ballots?.applied == true) {
                                        stringResource(Res.string.lf_vote_passed)
                                    } else {
                                        stringResource(Res.string.lf_vote)
                                    },
                                    style = FlText.caption1.copy(fontWeight = FlText.emphasized),
                                    color = scheme.onSurface,
                                )
                                Spacer(Modifier.height(8.dp))
                                BallotGroup(
                                    title = stringResource(Res.string.lf_dim_level),
                                    dimension = LevelBallotDimensions.LEVEL,
                                    options = levelOptions(),
                                    ballots = ballots,
                                    enabled = authorId.isNotEmpty() && !votingBallot,
                                    singleColumn = singleColumn,
                                    onPick = { pick(LevelBallotDimensions.LEVEL, it) },
                                )
                                Spacer(Modifier.height(12.dp))
                                BallotGroup(
                                    title = stringResource(Res.string.lf_dim_impact),
                                    dimension = LevelBallotDimensions.IMPACT,
                                    options = impactOptions(),
                                    ballots = ballots,
                                    enabled = authorId.isNotEmpty() && !votingBallot,
                                    singleColumn = singleColumn,
                                    onPick = { pick(LevelBallotDimensions.IMPACT, it) },
                                )
                                Spacer(Modifier.height(12.dp))
                                BallotGroup(
                                    title = stringResource(Res.string.lf_dim_system),
                                    dimension = LevelBallotDimensions.SYSTEM,
                                    options = systemOptions(),
                                    ballots = ballots,
                                    enabled = authorId.isNotEmpty() && !votingBallot,
                                    singleColumn = singleColumn,
                                    onPick = { pick(LevelBallotDimensions.SYSTEM, it) },
                                )
                                Spacer(Modifier.height(12.dp))
                                // 第四组：章。前三组问「该不该删」，这一组问「它犯了什么罪」——所以它不并进
                                // 上面任何一组，也不参与那三组的百分比。票够了才盖到详情页上。
                                StampGroup(
                                    stamps = stamps,
                                    enabled = authorId.isNotEmpty() && !votingBallot,
                                    onPick = { pickStamp(it) },
                                )
                                Spacer(Modifier.height(12.dp))
                                // 「选这一档会发生什么」跟着**我投的级别**走；还没选、或选的是
                                // 「不知道」时整块不画：它不是一档，硬拿名单那一档顶上等于替用户表态。
                                val myLevel = ballots?.mineOf(LevelBallotDimensions.LEVEL)
                                val pickedLevel = myLevel
                                    ?.takeIf { it != LevelBallotChoices.UNKNOWN }
                                    ?.let { AppBadgeInfo.byNameIgnoreCaseOrNull(it) }
                                if (pickedLevel != null) {
                                    Spacer(Modifier.height(9.dp))
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = stringResource(Res.string.lf_my_pick),
                                            style = FlText.caption2.copy(fontWeight = FlText.emphasized),
                                            color = scheme.onSurfaceVariant,
                                        )
                                        Spacer(Modifier.weight(1f))
                                        // 两枚标记就在标题这一行：会破坏功能 / 可能卡在开机。
                                        BadgeImpactTags(pickedLevel)
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = badgeRiskSummary(pickedLevel),
                                        style = FlText.caption1.copy(fontWeight = FlText.emphasized),
                                        color = scheme.onSurface,
                                    )
                                    // 依据是选填的，而且只在用户选了级别之后才出现：先让选项本身干净。
                                    Spacer(Modifier.height(8.dp))
                                    OutlinedTextField(
                                        value = note,
                                        onValueChange = { note = it.take(300) },
                                        modifier = Modifier.fillMaxWidth(),
                                        textStyle = FlText.caption1,
                                        minLines = 2,
                                        maxLines = 4,
                                        label = {
                                            Text(
                                                text = stringResource(Res.string.lf_reason_label),
                                                style = FlText.caption2,
                                            )
                                        },
                                        placeholder = {
                                            Text(
                                                text = stringResource(Res.string.lf_optional),
                                                style = FlText.caption1,
                                                color = scheme.outline,
                                            )
                                        },
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = notice ?: if (votingBallot) {
                                            stringResource(Res.string.lf_recording)
                                        } else {
                                            stringResource(Res.string.lf_rule, needed, "${(shareNeeded * 100).toInt()}%")
                                        },
                                        style = FlText.caption2,
                                        color = if (notice != null && noticeError) {
                                            scheme.error
                                        } else {
                                            scheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (pickedLevel != null) {
                                        Spacer(Modifier.width(8.dp))
                                        // 「依据」是唯一需要自己按一下的东西：选了级别之后，写下来的话
                                        // 要重新提交那一票才会存进去（选项本身点一下就已经记上了）。
                                        val canSubmit = note.isNotBlank() && !votingBallot
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(percent = 50))
                                                .background(
                                                    if (canSubmit) scheme.primary
                                                    else FlSurfaceLevel.Inset.colorOf(scheme),
                                                )
                                                .clickable(enabled = canSubmit) { submitNote() }
                                                .padding(horizontal = 14.dp, vertical = 7.dp),
                                        ) {
                                            Text(
                                                text = stringResource(Res.string.lf_submit_reason),
                                                style = FlText.caption2.copy(fontWeight = FlText.emphasized),
                                                color = if (canSubmit) scheme.onPrimary else scheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // 一张独立的卡：**提交自己的判断**。上面三组是投票（算百分比、够票就结算），
                        // 这一张是一条带署名与依据的提案（`level_fixes`）；提交完立刻挂在下面的「提案」里。
                        item {
                            Card {
                                Text(
                                    text = stringResource(Res.string.lf_propose),
                                    style = FlText.caption1.copy(fontWeight = FlText.emphasized),
                                    color = scheme.onSurface,
                                )
                                Spacer(Modifier.height(8.dp))
                                ProposalLevelPicker(
                                    selected = proposalLevel,
                                    enabled = authorId.isNotEmpty() && !votingBallot,
                                    singleColumn = singleColumn,
                                    onPick = { proposalLevel = it },
                                )
                                if (proposalLevel.isNotEmpty()) {
                                    Spacer(Modifier.height(8.dp))
                                    OutlinedTextField(
                                        value = proposalNote,
                                        onValueChange = { proposalNote = it.take(300) },
                                        modifier = Modifier.fillMaxWidth(),
                                        textStyle = FlText.caption1,
                                        minLines = 2,
                                        maxLines = 4,
                                        // 与上面那个「依据」框是两件事：那个挂在级别那一票上，这个是提案自己的。
                                        label = {
                                            Text(
                                                text = stringResource(Res.string.lf_reason_label),
                                                style = FlText.caption2,
                                            )
                                        },
                                        placeholder = {
                                            Text(
                                                text = stringResource(Res.string.lf_optional),
                                                style = FlText.caption1,
                                                color = scheme.outline,
                                            )
                                        },
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = proposalNotice ?: if (votingBallot) {
                                            stringResource(Res.string.lf_recording)
                                        } else {
                                            stringResource(Res.string.lf_rule, needed, "${(shareNeeded * 100).toInt()}%")
                                        },
                                        style = FlText.caption2,
                                        color = if (proposalNotice != null && proposalNoticeError) {
                                            scheme.error
                                        } else {
                                            scheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.weight(1f),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    val canSubmitProposal = proposalLevel.isNotEmpty() && !votingBallot
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(percent = 50))
                                            .background(
                                                if (canSubmitProposal) scheme.primary
                                                else FlSurfaceLevel.Inset.colorOf(scheme),
                                            )
                                            .clickable(enabled = canSubmitProposal) { submitProposal() }
                                            .padding(horizontal = 14.dp, vertical = 7.dp),
                                    ) {
                                        Text(
                                            text = stringResource(Res.string.lf_propose_submit),
                                            style = FlText.caption2.copy(fontWeight = FlText.emphasized),
                                            color = if (canSubmitProposal) scheme.onPrimary else scheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }

                        // 待处理的提案列表：小标题 + 计数胶囊，与「投票历史」那一行同一个层级。
                        item {
                            SectionHeader(
                                title = stringResource(Res.string.lf_proposals),
                                count = pendingProposals.size,
                            )
                        }
                        if (pendingProposals.isEmpty()) {
                            item {
                                Text(
                                    text = stringResource(Res.string.lf_proposals_empty),
                                    style = FlText.footnote,
                                    color = scheme.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 4.dp, top = 6.dp, bottom = 6.dp),
                                )
                            }
                        } else {
                            items(pendingProposals) { fix -> ProposalRow(fix) }
                        }
                    }
                }

                LevelFixPage.VOTE_HISTORY -> {
                    item {
                        SectionHeader(
                            title = stringResource(Res.string.lf_vote_history),
                            count = history.size,
                        )
                    }
                    when {
                        loading && history.isEmpty() -> item {
                            Text(
                                text = "…",
                                style = FlText.footnote,
                                modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 8.dp),
                            )
                        }

                        history.isEmpty() -> item {
                            Text(
                                text = loadError ?: stringResource(Res.string.lf_history_empty),
                                style = FlText.footnote,
                                color = scheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 4.dp, top = 6.dp, bottom = 6.dp),
                            )
                        }

                        else -> {
                            loadError?.let { reason ->
                                item {
                                    Text(
                                        text = stringResource(Res.string.lf_refresh_failed, reason),
                                        style = FlText.caption2,
                                        color = scheme.error,
                                        modifier = Modifier.padding(start = 4.dp, top = 2.dp),
                                    )
                                }
                            }
                            items(history) { entry ->
                                BallotHistoryRow(entry)
                            }
                        }
                    }
                }

                LevelFixPage.FIX_HISTORY -> {
                    item {
                        SectionHeader(
                            title = stringResource(Res.string.lf_history),
                            count = acceptedFixes.size,
                        )
                    }
                    item {
                        Text(
                            text = stringResource(
                                Res.string.lf_fix_history_rule,
                                needed,
                                "${(shareNeeded * 100).toInt()}%",
                            ),
                            style = FlText.caption2,
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 4.dp, top = 2.dp),
                        )
                    }
                    if (acceptedFixes.isEmpty()) {
                        item {
                            Text(
                                text = stringResource(Res.string.lf_fix_history_empty),
                                style = FlText.footnote,
                                color = scheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 4.dp, top = 6.dp, bottom = 6.dp),
                            )
                        }
                    } else {
                        items(acceptedFixes) { fix ->
                            FixHistoryRow(fix = fix, ballots = ballots)
                        }
                    }
                }
            }
        }
    }
}

/** 页面底部的三格 Dock：与电池页那种局部底栏同一形态，不是全局导航栏。 */
private enum class LevelFixPage { VOTE, VOTE_HISTORY, FIX_HISTORY }

@Composable
private fun LevelFixDock(
    selected: LevelFixPage,
    onSelect: (LevelFixPage) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .background(scheme.surface)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LevelFixDockItem(
            glyph = FlGlyphs.checkCircle,
            label = stringResource(Res.string.lf_vote),
            selected = selected == LevelFixPage.VOTE,
        ) { onSelect(LevelFixPage.VOTE) }
        LevelFixDockItem(
            glyph = FlGlyphs.logs,
            label = stringResource(Res.string.lf_vote_history),
            selected = selected == LevelFixPage.VOTE_HISTORY,
        ) { onSelect(LevelFixPage.VOTE_HISTORY) }
        LevelFixDockItem(
            glyph = FlGlyphs.edit,
            label = stringResource(Res.string.lf_history),
            selected = selected == LevelFixPage.FIX_HISTORY,
        ) { onSelect(LevelFixPage.FIX_HISTORY) }
    }
}

@Composable
private fun LevelFixDockItem(
    glyph: io.github.samolego.canta.ui.fl.FlGlyph,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        FlGlyphIcon(glyph = glyph, size = 19.dp, tint = scheme.onSurface)
        Text(
            text = label,
            style = FlText.caption1.copy(fontWeight = if (selected) FlText.emphasized else null),
            color = scheme.onSurface,
            maxLines = 1,
        )
    }
}

@Composable
private fun SectionHeader(title: String, count: Int) {
    val scheme = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(start = 2.dp, top = 4.dp),
    ) {
        Text(
            text = title,
            style = FlText.caption1.copy(fontWeight = FlText.emphasized),
            color = scheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = "$count",
            style = FlText.caption2,
            color = scheme.onSurfaceVariant,
            modifier = Modifier
                .clip(RoundedCornerShape(percent = 50))
                .background(FlSurfaceLevel.Inset.colorOf(scheme))
                .padding(horizontal = 6.dp, vertical = 1.dp),
        )
    }
}

/**
 * 三个维度的选项，key 就是后端约束里那套值。
 *
 * 级别只有四档：`System` 不在这里——它回答的是第三组「是不是系统应用」，不是什么级别。
 */
/** 选项块里那一枚徽标：级别用档位徽标，后果用后果标记，系统应用用 sys，其余不画。 */
private sealed interface BallotBadge {
    data class Level(val level: AppBadgeInfo) : BallotBadge
    data class Impact(val impact: BadgeImpact) : BallotBadge
    data object SystemApp : BallotBadge
    data object None : BallotBadge
}

/** 一个选项：后端接收的 key、界面上的名字、前面那枚徽标。 */
private data class BallotOption(
    val choice: String,
    val label: String,
    val badge: BallotBadge,
)

/**
 * 级别只有四档：`System` 不在这里——它回答的是第三组「是不是系统应用」，不是什么级别。
 * 徽标沿用列表那套（颜色也是），页面不另造一套。
 *
 * 最后一档是「不知道」：没见过这个包的人不该被逼着在四档里挑一个（挑错了还会在历史里挂着）。
 * 它没有徽标、不算进百分比，后端结算时也排除（见 [LevelBallotChoices.UNKNOWN]）。
 */
@Composable
private fun levelOptions(): List<BallotOption> = listOf(
    BallotOption("Recommended", stringResource(Res.string.lf_opt_recommended), BallotBadge.Level(AppBadgeInfo.RECOMMENDED)),
    BallotOption("Advanced", stringResource(Res.string.lf_opt_advanced), BallotBadge.Level(AppBadgeInfo.ADVANCED)),
    BallotOption("Expert", stringResource(Res.string.lf_opt_expert), BallotBadge.Level(AppBadgeInfo.EXPERT)),
    BallotOption("Unsafe", stringResource(Res.string.lf_opt_unsafe), BallotBadge.Level(AppBadgeInfo.UNSAFE)),
    BallotOption(LevelBallotChoices.UNKNOWN, stringResource(Res.string.lf_opt_unknown), BallotBadge.None),
)

/** 后果：删了会不会破坏功能 / 会不会卡在开机；没见过就说「不知道」。 */
@Composable
private fun impactOptions(): List<BallotOption> = listOf(
    BallotOption("breaks", stringResource(Res.string.lf_opt_breaks), BallotBadge.Impact(BadgeImpact.BREAKS_FEATURES)),
    BallotOption("bootloop", stringResource(Res.string.lf_opt_bootloop), BallotBadge.Impact(BadgeImpact.BOOTLOOP)),
    BallotOption(LevelBallotChoices.UNKNOWN, stringResource(Res.string.lf_opt_unknown), BallotBadge.None),
)

/** 系统应用：是不是随机器预装的那一类；不确定就说「不知道」。 */
@Composable
private fun systemOptions(): List<BallotOption> = listOf(
    BallotOption("yes", stringResource(Res.string.lf_opt_yes), BallotBadge.SystemApp),
    BallotOption("no", stringResource(Res.string.lf_opt_no), BallotBadge.None),
    BallotOption(LevelBallotChoices.UNKNOWN, stringResource(Res.string.lf_opt_unknown), BallotBadge.None),
)

/**
 * 第四组：印章。选项本身就是一枚小章，让人投票的时候就看到盖在详情页上长什么样。
 *
 * 与 [BallotGroup] 有一处不同：右边显示的是**票数**，不是百分比。首发只有六个词，票数普遍是个位数，
 * 一张 0% / 17% / 33% 的表会把「还没人盖」说得太郑重；占比只在结算门槛上起作用（[Stamps.SHARE_NEEDED]）。
 */
@Composable
private fun StampGroup(
    stamps: StampSummary?,
    enabled: Boolean,
    onPick: (String) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val mine = stamps?.mine
    val applied = stamps?.applied.orEmpty()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(Res.string.lf_stamp),
                style = FlText.caption2.copy(fontWeight = FlText.emphasized),
                color = scheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            // 已经盖上去的是哪一枚，就写在标题这一行；没盖就问它犯了什么罪。
            Text(
                text = if (applied.isNotEmpty()) {
                    stringResource(Res.string.lf_stamped, applied)
                } else {
                    stringResource(Res.string.lf_crime)
                },
                style = FlText.caption2.copy(fontWeight = FlText.emphasized),
                color = if (applied.isNotEmpty()) StampInk.colorOf(applied) else scheme.outline,
            )
        }
        Stamps.TITLES.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                pair.forEach { title ->
                    val picked = mine == title
                    val votes = stamps?.votesOf(title) ?: 0
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            // 选中用这一枚章自己的墨色：红章被选是红的，橙章被选是橙的，
                            // 换成主题色就看不出自己选的是哪一档了。
                            .background(
                                if (picked) StampInk.colorOf(title).copy(alpha = 0.10f)
                                else FlSurfaceLevel.Inset.colorOf(scheme),
                            )
                            .border(
                                width = if (picked) 1.5.dp else 1.dp,
                                color = if (picked) StampInk.colorOf(title) else Color.Transparent,
                                shape = RoundedCornerShape(10.dp),
                            )
                            .clickable(enabled = enabled) { onPick(title) }
                            .padding(horizontal = 9.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        StampChip(text = title, selected = picked)
                        Spacer(Modifier.width(7.dp))
                        Text(
                            text = if (votes > 0) stringResource(Res.string.lf_votes_n, votes) else stringResource(Res.string.lf_no_one),
                            style = FlText.caption2.copy(
                                fontWeight = if (picked) FlText.emphasized else null,
                            ),
                            color = if (picked) scheme.onSurface else scheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
                // 单数行：占住右半格，别让最后一枚撑满整行。
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        Text(
            text = stringResource(
                Res.string.lf_stamp_rule,
                stamps?.needed ?: Stamps.NEEDED,
                ((stamps?.shareNeeded ?: Stamps.SHARE_NEEDED) * 100).toInt(),
            ),
            style = FlText.caption2,
            color = scheme.outline,
        )
    }
}

/**
 * 三个维度共用的选项块：标题 + 选项；每项右侧是**本维度内**的百分比。
 *
 * 默认一行两个（每项只要放得下徽标、名字和一个百分比就够了）；右上角切换后一行一个，
 * 文字更长时不用挤在半个屏宽里。百分比按维度各自归一，不跨维度相加。
 *
 * 每组最后一项是「不知道」：它没有徽标、不参与归一（不进分母），右侧显示的是它自己的票数。
 */
@Composable
private fun BallotGroup(
    title: String,
    dimension: String,
    options: List<BallotOption>,
    ballots: LevelBallots?,
    enabled: Boolean,
    singleColumn: Boolean,
    onPick: (String) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            style = FlText.caption2.copy(fontWeight = FlText.emphasized),
            color = scheme.onSurfaceVariant,
        )
        if (singleColumn) {
            options.forEach { option ->
                BallotOptionRow(
                    option = option,
                    dimension = dimension,
                    ballots = ballots,
                    enabled = enabled,
                    modifier = Modifier.fillMaxWidth(),
                    onPick = onPick,
                )
            }
        } else {
            options.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    pair.forEach { option ->
                        BallotOptionRow(
                            option = option,
                            dimension = dimension,
                            ballots = ballots,
                            enabled = enabled,
                            modifier = Modifier.weight(1f),
                            onPick = onPick,
                        )
                    }
                    // 单数行：占住右半格，别让最后一项撑满整行。
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun BallotOptionRow(
    option: BallotOption,
    dimension: String,
    ballots: LevelBallots?,
    enabled: Boolean,
    modifier: Modifier,
    onPick: (String) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val picked = ballots?.mineOf(dimension) == option.choice
    val percent = ballots?.percent(dimension, option.choice) ?: 0
    val isUnknown = option.choice == LevelBallotChoices.UNKNOWN
    val unknownVotes = ballots?.votesOf(dimension, option.choice) ?: 0
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            // 选中用统一的主题色；未选中就是这一页原来的底色，徽标各自保留原本的颜色。
            .background(
                if (picked) scheme.primary.copy(alpha = 0.12f)
                else FlSurfaceLevel.Inset.colorOf(scheme),
            )
            .border(
                width = if (picked) 1.5.dp else 1.dp,
                color = if (picked) scheme.primary else Color.Transparent,
                shape = RoundedCornerShape(10.dp),
            )
            .clickable(enabled = enabled) { onPick(option.choice) }
            .padding(horizontal = 9.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 徽标保持它本来的颜色（那是它的身份）；选中只把这一块的底色、边框、
        // 名字和百分比换成主题色，两者不冲突。
        when (val badge = option.badge) {
            is BallotBadge.Level -> AppBadge(badge.level)
            is BallotBadge.Impact -> BadgeImpactTag(badge.impact)
            BallotBadge.SystemApp -> SystemBadge()
            BallotBadge.None -> Unit
        }
        if (option.badge !is BallotBadge.None) Spacer(Modifier.width(5.dp))
        Text(
            text = option.label,
            style = FlText.caption2.copy(
                fontWeight = if (picked) FlText.emphasized else null,
            ),
            color = if (picked) scheme.primary else scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(4.dp))
        // 右侧数字：真实选项是这一项在本维度里的占比；「不知道」不参与这个算法，
        // 所以显示它自己的票数（0 票就不显示，别写一个误导人的 "0%"）。
        Text(
            text = if (isUnknown) {
                if (unknownVotes > 0) stringResource(Res.string.lf_votes_suffix, unknownVotes) else ""
            } else {
                "$percent%"
            },
            style = FlText.caption2.copy(fontWeight = FlText.emphasized),
            color = if (picked) scheme.primary else scheme.onSurfaceVariant,
        )
    }
}

/** 一条投票记录：某人在某一组投了什么、什么时候；点击展开后可看选填的依据。 */
@Composable
private fun BallotHistoryRow(entry: LevelBallotEntry) {
    var expanded by remember(entry) { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    // 「不知道」不是任何一档，也就没有徽标：它会落到 else 分支被当成 breaks/否 画错。
    val undecided = entry.choice == LevelBallotChoices.UNKNOWN
    val badge = when {
        undecided -> null
        entry.dimension == LevelBallotDimensions.LEVEL -> AppBadgeInfo.byNameIgnoreCaseOrNull(entry.choice)
        else -> null
    }
    val impact = when {
        undecided -> null
        entry.dimension == LevelBallotDimensions.IMPACT -> when (entry.choice) {
            "bootloop" -> BadgeImpact.BOOTLOOP
            else -> BadgeImpact.BREAKS_FEATURES
        }
        else -> null
    }
    val label = when {
        undecided -> stringResource(Res.string.lf_unknown)
        entry.dimension == LevelBallotDimensions.LEVEL -> badge?.let { stringResource(it.nameRes) } ?: entry.choice
        entry.dimension == LevelBallotDimensions.IMPACT ->
            impact?.let { stringResource(it.labelRes) } ?: entry.choice
        entry.dimension == LevelBallotDimensions.SYSTEM -> if (entry.choice == "yes") stringResource(Res.string.lf_yes) else stringResource(Res.string.lf_no)
        else -> entry.choice
    }
    val dimensionLabel = when (entry.dimension) {
        LevelBallotDimensions.LEVEL -> stringResource(Res.string.lf_dim_level)
        LevelBallotDimensions.IMPACT -> stringResource(Res.string.lf_dim_impact)
        LevelBallotDimensions.SYSTEM -> stringResource(Res.string.lf_dim_system)
        else -> entry.dimension
    }
    val who = entry.name.ifBlank { stringResource(Res.string.lf_anon) }
    Card {
        Row(
            modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when {
                badge != null -> {
                    AppBadge(badge)
                    Spacer(Modifier.width(5.dp))
                }
                impact != null -> {
                    BadgeImpactTag(impact)
                    Spacer(Modifier.width(5.dp))
                }
                entry.dimension == LevelBallotDimensions.SYSTEM && entry.choice == "yes" -> {
                    SystemBadge()
                    Spacer(Modifier.width(5.dp))
                }
            }
            Text(
                text = "$dimensionLabel · " + stringResource(Res.string.lf_entry_label, label, who),
                style = FlText.caption1.copy(fontWeight = FlText.emphasized),
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = relativeStampText(entry.at),
                style = FlText.caption2,
                color = scheme.outline,
                maxLines = 1,
            )
            Spacer(Modifier.width(4.dp))
            FlGlyphIcon(
                glyph = if (expanded) FlGlyphs.chevronDown else FlGlyphs.chevronForward,
                size = 16.dp,
                tint = scheme.outline,
            )
        }
        if (expanded) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = entry.note.ifBlank { stringResource(Res.string.lf_no_reason) },
                style = FlText.caption2,
                color = if (entry.note.isBlank()) scheme.outline else scheme.onSurfaceVariant,
            )
        }
    }
}

/** 一条真正通过的修正：改成了哪一档、谁提的、什么时候、当前级别票数与占比、依据。 */
@Composable
private fun FixHistoryRow(fix: LevelFix, ballots: LevelBallots?) {
    val scheme = MaterialTheme.colorScheme
    val badge = AppBadgeInfo.byNameIgnoreCaseOrNull(fix.removal)
    val appliedAt = fix.appliedAt.ifBlank { fix.createdAt }
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (badge != null) {
                AppBadge(badge)
                Spacer(Modifier.width(5.dp))
            }
            Text(
                text = stringResource(
                    Res.string.lf_entry_label,
                    badge?.let { stringResource(it.nameRes) } ?: fix.removal,
                    fix.author.ifBlank { stringResource(Res.string.lf_anon) },
                ),
                style = FlText.caption1.copy(fontWeight = FlText.emphasized),
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(Res.string.lf_fix_applied_at, relativeStampText(appliedAt)),
            style = FlText.caption2,
            color = scheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(2.dp))
        val decided = ballots?.decidedTotalOf(LevelBallotDimensions.LEVEL) ?: 0
        val levelVotes = ballots?.votesOf(LevelBallotDimensions.LEVEL, fix.removal) ?: 0
        val hasBallotStats = ballots != null && decided > 0 && levelVotes > 0
        Text(
            text = if (hasBallotStats) {
                stringResource(
                    Res.string.lf_fix_history_votes,
                    decided,
                    "${ballots!!.percent(LevelBallotDimensions.LEVEL, fix.removal)}%",
                )
            } else {
                stringResource(Res.string.lf_proposal_votes, fix.agrees, fix.disagrees)
            },
            style = FlText.caption2,
            color = scheme.onSurfaceVariant,
        )
        // 依据按界面语言挑一条（边缘投影给的是 `notes` 这个 map）。
        val reason = fix.notes.values.firstOrNull { it.isNotBlank() }.orEmpty()
        if (reason.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = reason,
                style = FlText.caption2,
                color = scheme.onSurfaceVariant,
            )
        }
    }
}

/** 这一页里统一的卡片底：与「描述修正」那一页同一套（14dp 圆角、Block 层、12/10 内边距）。 */
@Composable
private fun Card(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(FlSurfaceLevel.Block.colorOf(MaterialTheme.colorScheme))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        content = content,
    )
}

/**
 * 「提交我的判断」那四个档位：级别那四档（`System` 不在这里，它回答的是「是不是系统应用」）。
 *
 * 与 [BallotGroup] 的区别只有一处：右边没有百分比 —— 这里选的是**我要提哪一档**，不是别人已经投了
 * 多少。所以它只标出自己选中了哪一档。
 */
@Composable
private fun ProposalLevelPicker(
    selected: String,
    enabled: Boolean,
    singleColumn: Boolean,
    onPick: (String) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    // 「不知道」不是一档，提案里没有它（后端 `level_fix_add` 的档位名单同样没有）。
    val options = levelOptions().filter { it.choice != LevelBallotChoices.UNKNOWN }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (singleColumn) {
            options.forEach { option ->
                ProposalOptionRow(option, selected, enabled, Modifier.fillMaxWidth(), onPick)
            }
        } else {
            options.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    pair.forEach { option ->
                        ProposalOptionRow(option, selected, enabled, Modifier.weight(1f), onPick)
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun ProposalOptionRow(
    option: BallotOption,
    selected: String,
    enabled: Boolean,
    modifier: Modifier,
    onPick: (String) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val picked = selected == option.choice
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (picked) scheme.primary.copy(alpha = 0.12f)
                else FlSurfaceLevel.Inset.colorOf(scheme),
            )
            .border(
                width = if (picked) 1.5.dp else 1.dp,
                color = if (picked) scheme.primary else Color.Transparent,
                shape = RoundedCornerShape(10.dp),
            )
            .clickable(enabled = enabled) { onPick(option.choice) }
            .padding(horizontal = 9.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (val badge = option.badge) {
            is BallotBadge.Level -> AppBadge(badge.level)
            is BallotBadge.Impact -> BadgeImpactTag(badge.impact)
            BallotBadge.SystemApp -> SystemBadge()
            BallotBadge.None -> Unit
        }
        if (option.badge !is BallotBadge.None) Spacer(Modifier.width(5.dp))
        Text(
            text = option.label,
            style = FlText.caption2.copy(
                fontWeight = if (picked) FlText.emphasized else null,
            ),
            color = if (picked) scheme.primary else scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

/** 一条提案：提成什么样、谁提的、票数，以及（级别那条）写下的依据。 */
@Composable
private fun ProposalRow(fix: LevelFix) {
    val scheme = MaterialTheme.colorScheme
    val badge = AppBadgeInfo.byNameIgnoreCaseOrNull(fix.removal)
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (badge != null) {
                AppBadge(badge)
                Spacer(Modifier.width(5.dp))
            }
            Text(
                text = stringResource(
                    Res.string.lf_entry_label,
                    badge?.let { stringResource(it.nameRes) } ?: fix.removal,
                    fix.author.ifBlank { stringResource(Res.string.lf_anon) },
                ),
                style = FlText.caption1.copy(fontWeight = FlText.emphasized),
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = stringResource(Res.string.lf_proposal_votes, fix.agrees, fix.disagrees),
                style = FlText.caption2,
                color = scheme.outline,
                maxLines = 1,
            )
        }
        // 依据按界面语言挑一条（边缘投影给的是 `notes` 这个 map）。
        val reason = fix.notes.values.firstOrNull { it.isNotBlank() }.orEmpty()
        if (reason.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = reason,
                style = FlText.caption2,
                color = scheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 「刚提交的那条」与「刚读回来的那份」合并。
 *
 * 为什么需要它：边缘的 `GET /api/v1/level-fixes` 外面还有一层边缘缓存（`snapshot-read.js` 的
 * `cachePut`，只对匿名读生效，最长 5 分钟），所以提交完立刻读回来的那份**可能还没有自己那条**——
 * 用户就会看到「提交成功了，可列表里没有」，与抽屉里那句「已提交」自相矛盾。
 *
 * 规则只有一条：新鲜那份为准；如果本机刚提的那条不在里面，就留着它。同一个人同一个包，后端是
 * **改写**那条悬空提案而不是新增，所以最多留一条，不会无限堆。
 */
private fun mergeOwnProposal(
    fresh: List<LevelFix>,
    known: List<LevelFix>,
    authorId: String,
): List<LevelFix> {
    if (authorId.isEmpty()) return fresh
    val freshIds = fresh.mapTo(mutableSetOf()) { it.id }
    val pending = known.firstOrNull { it.authorId == authorId && !it.applied && it.id !in freshIds }
        ?: return fresh
    return listOf(pending) + fresh
}
