package io.github.samolego.canta.ui.screen

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.samolego.canta.data.cache.ScreenCache
import io.github.samolego.canta.data.community.COMMENT_REPORT_BAN_THRESHOLD
import io.github.samolego.canta.data.community.CommentReportCase
import io.github.samolego.canta.data.community.CommentReportVote
import io.github.samolego.canta.data.community.CommentReportVoteResult
import io.github.samolego.canta.data.community.PlanRepository
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.close
import io.github.samolego.canta.generated.resources.jury_author
import io.github.samolego.canta.generated.resources.jury_busy
import io.github.samolego.canta.generated.resources.jury_cannot_vote
import io.github.samolego.canta.generated.resources.jury_cannot_vote_own
import io.github.samolego.canta.generated.resources.jury_detail_banned_user
import io.github.samolego.canta.generated.resources.jury_detail_no_votes
import io.github.samolego.canta.generated.resources.jury_detail_open_comment
import io.github.samolego.canta.generated.resources.jury_detail_processed_at
import io.github.samolego.canta.generated.resources.jury_detail_title
import io.github.samolego.canta.generated.resources.jury_detail_votes
import io.github.samolego.canta.generated.resources.jury_empty_pending
import io.github.samolego.canta.generated.resources.jury_empty_pending_hint
import io.github.samolego.canta.generated.resources.jury_empty_processed
import io.github.samolego.canta.generated.resources.jury_expires_in
import io.github.samolego.canta.generated.resources.jury_footnote
import io.github.samolego.canta.generated.resources.jury_hero_eyebrow
import io.github.samolego.canta.generated.resources.jury_hero_hint
import io.github.samolego.canta.generated.resources.jury_hero_title
import io.github.samolego.canta.generated.resources.jury_load_failed
import io.github.samolego.canta.generated.resources.jury_loading
import io.github.samolego.canta.generated.resources.jury_retry
import io.github.samolego.canta.generated.resources.jury_section_pending
import io.github.samolego.canta.generated.resources.jury_section_processed
import io.github.samolego.canta.generated.resources.jury_status_banned
import io.github.samolego.canta.generated.resources.jury_status_pending
import io.github.samolego.canta.generated.resources.jury_tab_pending
import io.github.samolego.canta.generated.resources.jury_tab_processed
import io.github.samolego.canta.generated.resources.jury_target_airport
import io.github.samolego.canta.generated.resources.jury_target_app
import io.github.samolego.canta.generated.resources.jury_target_generic
import io.github.samolego.canta.generated.resources.jury_target_plan
import io.github.samolego.canta.generated.resources.jury_target_recommend
import io.github.samolego.canta.generated.resources.jury_title
import io.github.samolego.canta.generated.resources.jury_vote_agree
import io.github.samolego.canta.generated.resources.jury_vote_agreed
import io.github.samolego.canta.generated.resources.jury_vote_banned
import io.github.samolego.canta.generated.resources.jury_vote_disagree
import io.github.samolego.canta.generated.resources.jury_vote_disagreed
import io.github.samolego.canta.generated.resources.jury_vote_failed
import io.github.samolego.canta.generated.resources.jury_votes_disagree
import io.github.samolego.canta.generated.resources.jury_votes_final
import io.github.samolego.canta.generated.resources.jury_votes_need
import io.github.samolego.canta.ui.component.CantaDialog
import io.github.samolego.canta.ui.component.CommentReportUiState
import io.github.samolego.canta.ui.component.EmotionText
import io.github.samolego.canta.ui.component.PersonAvatar
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.ui.component.WIDE_DIALOG_WIDTH
import io.github.samolego.canta.ui.component.relativeStampText
import io.github.samolego.canta.ui.component.shortStamp
import io.github.samolego.canta.ui.fl.FlGlyphIcon
import io.github.samolego.canta.ui.fl.FlGlyphs
import io.github.samolego.canta.ui.fl.FlProgressBar
import io.github.samolego.canta.ui.fl.FlSegment
import io.github.samolego.canta.ui.fl.FlSegmentedControl
import io.github.samolego.canta.ui.fl.FlSurfaceLevel
import io.github.samolego.canta.ui.fl.FlTopBarCompactHeight
import io.github.samolego.canta.ui.fl.colorOf
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import io.github.samolego.canta.util.currentTimeMillis
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.stringResource

private fun CommentReportCase.withVote(result: CommentReportVoteResult): CommentReportCase = copy(
    status = result.status,
    agree = result.agree,
    disagree = result.disagree,
    myVote = result.myVote,
    resolvedAt = result.resolvedAt.ifBlank { resolvedAt },
    resolvedUserId = result.resolvedUserId.ifBlank { resolvedUserId },
)

@Serializable
private data class CommentJurySnapshot(
    val pending: List<CommentReportCase> = emptyList(),
    val processed: List<CommentReportCase> = emptyList(),
    val at: Long = 0L,
)

/**
 * 评论判官：被举报评论的评审队列。
 *
 * 顶部两个 tab：待评审（投票）与已处理（谁被封了、什么时间处理的）。每条案例都可以点开看
 * 判官明细，再跳到原评论所在页面。判官页面本身不写入封禁，10 票的逻辑在后端，客户端只显示
 * 后端回来的状态。
 */
@Composable
internal fun CommentJuryScreen(
    repository: PlanRepository?,
    viewer: String,
    onNavigateBack: () -> Unit,
    onOpenComment: (CommentReportCase) -> Unit,
    modifier: Modifier = Modifier,
    onMessage: (String) -> Unit = {},
    onPendingSeen: (Long) -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val cacheKey = pageCacheOwner(viewer)?.let { "screen:comment_jury:$it" }
    val cached = remember(cacheKey) {
        cacheKey?.let { ScreenCache.get<CommentJurySnapshot>(it) }?.takeIf { pageSnapshotFresh(it.at) }
    }
    var tab by remember { mutableIntStateOf(0) }
    var pending by remember(cacheKey) { mutableStateOf(cached?.pending.orEmpty()) }
    var processed by remember(cacheKey) { mutableStateOf(cached?.processed.orEmpty()) }
    var loading by remember(cacheKey) { mutableStateOf(cached == null) }
    var refreshing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var busyId by remember { mutableStateOf<Long?>(null) }
    var detail by remember(viewer) { mutableStateOf<CommentReportCase?>(null) }
    var reloadKey by remember(cacheKey) { mutableIntStateOf(0) }
    var nowMillis by remember { mutableStateOf(currentTimeMillis()) }
    var lastExpiryReloadAt by remember { mutableStateOf(0L) }
    val latestPending by rememberUpdatedState(pending)
    LaunchedEffect(viewer) {
        while (true) {
            delay(60_000L)
            val tick = currentTimeMillis()
            nowMillis = tick
            if (latestPending.any { (it.expiresAtMillis ?: Long.MAX_VALUE) <= tick } && tick - lastExpiryReloadAt >= 60_000L) {
                lastExpiryReloadAt = tick
                reloadKey++
            }
        }
    }

    val txtLoadFailed = stringResource(Res.string.jury_load_failed)
    val txtVoteFailed = stringResource(Res.string.jury_vote_failed)
    val txtVoteBanned = stringResource(Res.string.jury_vote_banned)

    LaunchedEffect(repository, reloadKey, viewer) {
        val repo = repository
        if (repo == null) {
            loading = false
            refreshing = false
            error = txtLoadFailed
            return@LaunchedEffect
        }
        if (reloadKey == 0 && cached != null && pageSnapshotFresh(cached.at) &&
            pending.none { (it.expiresAtMillis ?: Long.MAX_VALUE) <= currentTimeMillis() }
        ) {
            pending.maxOfOrNull { it.id }?.takeIf { it > 0L }?.let(onPendingSeen)
            CommentReportUiState.sync(pending + processed, currentTimeMillis())
            loading = false
            refreshing = false
            return@LaunchedEffect
        }
        if (pending.isEmpty() && processed.isEmpty()) loading = true
        val (freshPending, freshProcessed) = coroutineScope {
            val p = async { repo.commentReports("pending") }
            val d = async { repo.commentReports("processed") }
            p.await() to d.await()
        }
        if (freshPending != null) {
            pending = freshPending
            freshPending.maxOfOrNull { it.id }?.takeIf { it > 0L }?.let(onPendingSeen)
        }
        if (freshProcessed != null) processed = freshProcessed
        CommentReportUiState.sync(pending + processed, currentTimeMillis())
        if (freshPending != null || freshProcessed != null) {
            val at = if (freshPending != null && freshProcessed != null) currentTimeMillis() else 0L
            cacheKey?.let { ScreenCache.put(it, CommentJurySnapshot(pending, processed, at)) }
        }
        error = if (freshPending == null && freshProcessed == null) repo.lastError ?: txtLoadFailed else null
        loading = false
        refreshing = false
    }

    fun applyVote(caseId: Long, result: CommentReportVoteResult) {
        pending = pending.map { if (it.id == caseId) it.withVote(result) else it }
        processed = processed.map { if (it.id == caseId) it.withVote(result) else it }
        detail = detail?.let { if (it.id == caseId) it.withVote(result) else it }
        // 投票可能让案例跨队列，旧快照失效，不能给两张列表一起续期。
        ScreenCache.removeWithPrefix("screen:comment_jury:")
    }

    val vote: (CommentReportCase, Boolean) -> Unit = { case, agree ->
        val repo = repository
        if (repo == null || busyId != null) {
            onMessage(txtVoteFailed)
        } else {
            busyId = case.id
            scope.launch {
                val result = repo.voteCommentReport(case.id, agree)
                busyId = null
                if (result == null) {
                    onMessage(repo.lastError ?: txtVoteFailed)
                    if (repo.lastError?.contains("超时") == true) reloadKey++
                } else {
                    CommentReportUiState.update(case.commentId, result.status, result.agree, result.disagree, case.createdAt)
                    applyVote(case.id, result)
                    if (result.status == "banned") {
                        onMessage(txtVoteBanned)
                        reloadKey++
                    }
                }
            }
        }
    }

    val active = if (tab == 0) pending else processed
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() +
        FlTopBarCompactHeight - 8.dp

    Box(modifier = modifier.fillMaxSize().background(scheme.surface)) {
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                refreshing = true
                reloadKey++
            },
            modifier = Modifier.fillMaxSize(),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                state = listState,
                contentPadding = PaddingValues(top = topInset, bottom = 28.dp),
            ) {
                item(key = "tabs") {
                    FlSegmentedControl(
                        segments = listOf(
                            FlSegment("pending", stringResource(Res.string.jury_tab_pending)),
                            FlSegment("processed", stringResource(Res.string.jury_tab_processed)),
                        ),
                        selectedIndex = tab,
                        onSelect = {
                            tab = it
                            scope.launch { listState.scrollToItem(0) }
                        },
                        insetHorizontal = 16.dp,
                        verticalPadding = 4.dp,
                    )
                }
                item(key = "hero") {
                    JuryHeroCard(
                        pendingCount = pending.size,
                        processedCount = processed.size,
                    )
                }
                item(key = "section") {
                    JurySectionHeader(
                        label = stringResource(
                            if (tab == 0) Res.string.jury_section_pending else Res.string.jury_section_processed,
                        ),
                        count = active.size,
                    )
                }

                when {
                    loading && active.isEmpty() -> item(key = "loading") {
                        JuryLoadingCard(text = stringResource(Res.string.jury_loading))
                    }
                    error != null && active.isEmpty() -> item(key = "error") {
                        JuryErrorCard(
                            message = error ?: txtLoadFailed,
                            retryLabel = stringResource(Res.string.jury_retry),
                            onRetry = { reloadKey++ },
                        )
                    }
                    active.isEmpty() -> item(key = "empty") {
                        JuryEmptyCard(
                            title = stringResource(
                                if (tab == 0) Res.string.jury_empty_pending else Res.string.jury_empty_processed,
                            ),
                            hint = if (tab == 0) stringResource(Res.string.jury_empty_pending_hint) else "",
                        )
                    }
                    else -> items(active, key = { "report-${it.id}" }) { case ->
                        JuryCaseCard(
                            case = case,
                            viewer = viewer,
                            busy = busyId == case.id,
                            processed = tab != 0,
                            nowMillis = nowMillis,
                            onVote = { agree -> vote(case, agree) },
                            onOpen = { detail = case },
                        )
                    }
                }

                item(key = "foot") {
                    Text(
                        text = stringResource(Res.string.jury_footnote),
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                }
            }
        }
        Box(modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter)) {
            ScreenTopBar(
                title = stringResource(Res.string.jury_title),
                onNavigateBack = onNavigateBack,
                height = FlTopBarCompactHeight,
                titleGlyph = FlGlyphs.warning,
            )
        }
    }

    detail?.let { case ->
        JuryDetailDialog(
            case = case,
            onDismiss = { detail = null },
            onOpenComment = {
                detail = null
                onOpenComment(case)
            },
        )
    }
}

@Composable
private fun JuryHeroCard(pendingCount: Int, processedCount: Int) {
    val scheme = MaterialTheme.colorScheme
    val endColor = lerp(scheme.primary, scheme.onPrimary, 0.10f)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 2.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(Brush.linearGradient(listOf(scheme.primary, endColor)))
            .padding(horizontal = 20.dp, vertical = 18.dp),
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(x = 20.dp, y = (-25).dp)
                .size(104.dp)
                .clip(CircleShape)
                .background(scheme.onPrimary.copy(alpha = 0.09f)),
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .offset(x = (-12).dp, y = 19.dp)
                .size(62.dp)
                .clip(CircleShape)
                .background(scheme.onPrimary.copy(alpha = 0.08f)),
        )
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FlGlyphIcon(glyph = FlGlyphs.rules, size = 15.dp, tint = scheme.onPrimary)
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(Res.string.jury_hero_eyebrow),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onPrimary.copy(alpha = 0.86f),
                )
            }
            Text(
                text = stringResource(Res.string.jury_hero_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold,
                color = scheme.onPrimary,
                lineHeight = MaterialTheme.typography.headlineSmall.lineHeight,
            )
            Text(
                text = stringResource(Res.string.jury_hero_hint),
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onPrimary.copy(alpha = 0.84f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HeroStat(
                    label = stringResource(Res.string.jury_tab_pending),
                    count = pendingCount,
                )
                HeroStat(
                    label = stringResource(Res.string.jury_tab_processed),
                    count = processedCount,
                )
            }
        }
    }
}

@Composable
private fun HeroStat(label: String, count: Int) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(scheme.onPrimary.copy(alpha = 0.14f))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onPrimary.copy(alpha = 0.86f),
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = scheme.onPrimary,
        )
    }
}

@Composable
private fun JurySectionHeader(label: String, count: Int) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = scheme.onSurface,
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSecondaryContainer,
            modifier = Modifier
                .clip(RoundedCornerShape(percent = 50))
                .background(scheme.secondaryContainer)
                .padding(horizontal = 7.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun JuryCaseCard(
    case: CommentReportCase,
    viewer: String,
    busy: Boolean,
    processed: Boolean,
    nowMillis: Long,
    onVote: (Boolean) -> Unit,
    onOpen: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val authorLabel = case.commentAuthor.ifBlank { "#${case.commentAuthorId}" }
    val resolvedName = case.resolvedUserName.ifBlank {
        if (case.resolvedUserId.isBlank()) "" else "#${case.resolvedUserId}"
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(scheme.surfaceContainerLow)
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
            .clickable(onClick = onOpen)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PersonAvatar(
                name = authorLabel,
                owner = case.commentAuthorId,
                size = 34.dp,
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = authorLabel,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (case.commentAuthorId.isNotBlank()) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "#${case.commentAuthorId}",
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
                Text(
                    text = if (processed) {
                        stringResource(Res.string.jury_detail_processed_at, shortStamp(case.resolvedAt))
                    } else {
                        relativeStampText(case.createdAt)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            Spacer(Modifier.width(8.dp))
            JuryStatusPill(status = case.status)
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = reportTargetLabel(case),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = scheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(scheme.primary.copy(alpha = 0.10f))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }

        EmotionText(
            body = case.commentBody.ifBlank { "（评论内容已被删除）" },
            fontSize = 14,
            lineHeight = 21,
            color = scheme.onSurface,
            maxLines = 4,
        )

        if (!processed) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                case.expiresAtMillis?.let { expiresAt ->
                    val remainingMillis = (expiresAt - nowMillis).coerceAtLeast(0L)
                    val remainingMinutes = remainingMillis / 60_000L
                    Text(
                        text = stringResource(
                            Res.string.jury_expires_in,
                            (remainingMinutes / 60L).toInt(),
                            (remainingMinutes % 60L).toInt(),
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.error,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(
                            Res.string.jury_votes_need,
                            case.agree,
                            (COMMENT_REPORT_BAN_THRESHOLD - case.agree).coerceAtLeast(0),
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (case.agree >= COMMENT_REPORT_BAN_THRESHOLD) scheme.primary else scheme.error,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = stringResource(Res.string.jury_votes_disagree, case.disagree),
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
                FlProgressBar(
                    progress = case.agree.toFloat() / COMMENT_REPORT_BAN_THRESHOLD.toFloat(),
                )
            }

            if (!case.canVote) {
                Text(
                    text = if (viewer.isNotBlank() && viewer == case.commentAuthorId) {
                        stringResource(Res.string.jury_cannot_vote_own)
                    } else {
                        stringResource(Res.string.jury_cannot_vote)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { onVote(false) },
                    enabled = case.canVote && !busy,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = stringResource(
                            if (case.myVote == -1) Res.string.jury_vote_disagreed else Res.string.jury_vote_disagree,
                        ),
                        maxLines = 1,
                    )
                }
                Button(
                    onClick = { onVote(true) },
                    enabled = case.canVote && !busy,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (case.myVote == 1) scheme.primary else scheme.error,
                        contentColor = scheme.onPrimary,
                    ),
                ) {
                    Text(
                        text = if (busy) {
                            stringResource(Res.string.jury_busy)
                        } else {
                            stringResource(
                                if (case.myVote == 1) Res.string.jury_vote_agreed else Res.string.jury_vote_agree,
                            )
                        },
                        maxLines = 1,
                    )
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(Res.string.jury_votes_final, case.agree, case.disagree),
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
                if (resolvedName.isNotBlank()) {
                    Text(
                        text = stringResource(Res.string.jury_detail_banned_user, resolvedName),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.error,
                    )
                }
            }
        }
    }
}

@Composable
private fun JuryStatusPill(status: String) {
    val scheme = MaterialTheme.colorScheme
    val pending = status == "pending"
    val transition = rememberInfiniteTransition(label = "jury-status-pulse")
    val pulse by transition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "jury-status-dot",
    )
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(
                if (pending) scheme.error.copy(alpha = 0.10f) else scheme.primary.copy(alpha = 0.12f),
            )
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (pending) {
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(scheme.error.copy(alpha = pulse)),
            )
            Spacer(Modifier.width(4.dp))
        }
        Text(
            text = stringResource(
                if (pending) Res.string.jury_status_pending else Res.string.jury_status_banned,
            ),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = if (pending) scheme.error else scheme.primary,
        )
    }
}

@Composable
private fun reportTargetLabel(case: CommentReportCase): String {
    val kind = when (case.kind) {
        "app" -> stringResource(Res.string.jury_target_app)
        "plan" -> stringResource(Res.string.jury_target_plan)
        "airport" -> stringResource(Res.string.jury_target_airport)
        "recommend" -> stringResource(Res.string.jury_target_recommend)
        else -> stringResource(Res.string.jury_target_generic)
    }
    val target = case.targetTitle.ifBlank { case.target }
    return "$kind · $target"
}

@Composable
private fun JuryDetailDialog(
    case: CommentReportCase,
    onDismiss: () -> Unit,
    onOpenComment: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val authorLabel = case.commentAuthor.ifBlank { "#${case.commentAuthorId}" }
    CantaDialog(
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.jury_detail_title),
        widthFraction = WIDE_DIALOG_WIDTH,
        scrollable = true,
        buttons = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(Res.string.close))
            }
            Button(onClick = onOpenComment) {
                Text(stringResource(Res.string.jury_detail_open_comment))
            }
        },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PersonAvatar(
                name = authorLabel,
                owner = case.commentAuthorId,
                size = 30.dp,
            )
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(Res.string.jury_author) + " · " + authorLabel,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface,
                )
                Text(
                    text = reportTargetLabel(case),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            JuryStatusPill(status = case.status)
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = case.commentBody.ifBlank { "（评论内容已被删除）" },
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurface,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(FlSurfaceLevel.Page.raised.colorOf(scheme))
                .padding(horizontal = 10.dp, vertical = 9.dp),
        )
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = if (case.status == "pending") {
                    stringResource(
                        Res.string.jury_votes_need,
                        case.agree,
                        (COMMENT_REPORT_BAN_THRESHOLD - case.agree).coerceAtLeast(0),
                    )
                } else {
                    stringResource(Res.string.jury_votes_final, case.agree, case.disagree)
                },
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = scheme.primary,
            )
            if (case.status == "pending") {
                Spacer(Modifier.weight(1f))
                Text(
                    text = stringResource(Res.string.jury_votes_disagree, case.disagree),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        FlProgressBar(progress = case.agree.toFloat() / COMMENT_REPORT_BAN_THRESHOLD.toFloat())
        if (case.resolvedAt.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(Res.string.jury_detail_processed_at, shortStamp(case.resolvedAt)),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(Res.string.jury_detail_votes),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = scheme.onSurface,
        )
        Spacer(Modifier.height(4.dp))
        if (case.votes.isEmpty()) {
            Text(
                text = stringResource(Res.string.jury_detail_no_votes),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
            )
        } else {
            case.votes.forEach { vote ->
                JuryVoteRow(vote)
                Spacer(Modifier.height(2.dp))
            }
        }
    }
}

@Composable
private fun JuryVoteRow(vote: CommentReportVote) {
    val scheme = MaterialTheme.colorScheme
    val name = vote.voterName.ifBlank { "#${vote.voterId}" }
    val agree = vote.vote > 0
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PersonAvatar(name = name, owner = vote.voterId, size = 22.dp)
        Spacer(Modifier.width(7.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = name,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = shortStamp(vote.createdAt),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
            )
        }
        Text(
            text = stringResource(
                if (agree) Res.string.jury_vote_agree else Res.string.jury_vote_disagree,
            ),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = if (agree) scheme.error else scheme.onSurfaceVariant,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(
                    if (agree) scheme.error.copy(alpha = 0.10f) else scheme.surfaceContainerHighest,
                )
                .padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun JuryLoadingCard(text: String) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FlProgressBar(progress = null)
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun JuryErrorCard(message: String, retryLabel: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onErrorContainer,
        )
        TextButton(onClick = onRetry) {
            Text(retryLabel)
        }
    }
}

@Composable
private fun JuryEmptyCard(title: String, hint: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(FlSurfaceLevel.Block.colorOf(MaterialTheme.colorScheme))
            .padding(horizontal = 16.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (hint.isNotBlank()) {
            Text(
                text = hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
