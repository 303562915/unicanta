package io.github.samolego.canta.ui.screen

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.data.cache.ScreenCache
import io.github.samolego.canta.data.community.BUG_FEEDBACK_BODY_LIMIT
import io.github.samolego.canta.data.community.BUG_FEEDBACK_MAX_IMAGES
import io.github.samolego.canta.data.community.BUG_FEEDBACK_TITLE_LIMIT
import io.github.samolego.canta.data.community.BugFeedbackError
import io.github.samolego.canta.data.community.BugFeedbackException
import io.github.samolego.canta.data.community.BugFeedbackItem
import io.github.samolego.canta.data.community.BugFeedbackReply
import io.github.samolego.canta.data.community.BugFeedbackScope
import io.github.samolego.canta.data.community.BugFeedbackStatus
import io.github.samolego.canta.data.community.BugFeedbackStore
import io.github.samolego.canta.data.imagebed.ImageBed
import io.github.samolego.canta.data.preset.generateUuid
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.bug_feedback_add_images
import io.github.samolego.canta.generated.resources.bug_feedback_attachment_count
import io.github.samolego.canta.generated.resources.bug_feedback_body
import io.github.samolego.canta.generated.resources.bug_feedback_conflict
import io.github.samolego.canta.generated.resources.bug_feedback_description
import io.github.samolego.canta.generated.resources.bug_feedback_empty_all
import io.github.samolego.canta.generated.resources.bug_feedback_empty_fixed
import io.github.samolego.canta.generated.resources.bug_feedback_empty_mine
import io.github.samolego.canta.generated.resources.bug_feedback_forbidden
import io.github.samolego.canta.generated.resources.bug_feedback_identity_failed
import io.github.samolego.canta.generated.resources.bug_feedback_image_failed
import io.github.samolego.canta.generated.resources.bug_feedback_image_limit
import io.github.samolego.canta.generated.resources.bug_feedback_image_unreadable
import io.github.samolego.canta.generated.resources.bug_feedback_load_failed
import io.github.samolego.canta.generated.resources.bug_feedback_load_more
import io.github.samolego.canta.generated.resources.bug_feedback_new
import io.github.samolego.canta.generated.resources.bug_feedback_public_notice
import io.github.samolego.canta.generated.resources.bug_feedback_rate_limited
import io.github.samolego.canta.generated.resources.bug_feedback_remove_image
import io.github.samolego.canta.generated.resources.bug_feedback_reply_placeholder
import io.github.samolego.canta.generated.resources.bug_feedback_reply_send
import io.github.samolego.canta.generated.resources.bug_feedback_reply_sending
import io.github.samolego.canta.generated.resources.bug_feedback_report_title
import io.github.samolego.canta.generated.resources.bug_feedback_retry
import io.github.samolego.canta.generated.resources.bug_feedback_screenshot_count
import io.github.samolego.canta.generated.resources.bug_feedback_status_accepted
import io.github.samolego.canta.generated.resources.bug_feedback_status_fixed
import io.github.samolego.canta.generated.resources.bug_feedback_status_pending
import io.github.samolego.canta.generated.resources.bug_feedback_status_replied
import io.github.samolego.canta.generated.resources.bug_feedback_status_rejected
import io.github.samolego.canta.generated.resources.bug_feedback_submit
import io.github.samolego.canta.generated.resources.bug_feedback_submit_failed
import io.github.samolego.canta.generated.resources.bug_feedback_submitted
import io.github.samolego.canta.generated.resources.bug_feedback_submitting
import io.github.samolego.canta.generated.resources.bug_feedback_tab_all
import io.github.samolego.canta.generated.resources.bug_feedback_tab_fixed
import io.github.samolego.canta.generated.resources.bug_feedback_tab_mine
import io.github.samolego.canta.generated.resources.bug_feedback_title
import io.github.samolego.canta.generated.resources.bug_feedback_title_hint
import io.github.samolego.canta.generated.resources.refresh
import io.github.samolego.canta.ui.component.AppCardCorner
import io.github.samolego.canta.ui.component.AppCardInset
import io.github.samolego.canta.ui.component.ExpandIcon
import io.github.samolego.canta.ui.component.PostImageGrid
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.ui.component.relativeStampText
import io.github.samolego.canta.ui.fl.FlGlyphIcon
import io.github.samolego.canta.ui.fl.FlGlyphs
import io.github.samolego.canta.ui.fl.FlPalette
import io.github.samolego.canta.ui.fl.FlSegment
import io.github.samolego.canta.ui.fl.FlSegmentedControl
import io.github.samolego.canta.ui.fl.FlSurfaceLevel
import io.github.samolego.canta.ui.fl.FlText
import io.github.samolego.canta.ui.fl.colorOf
import io.github.samolego.canta.ui.fl.isDark
import io.github.samolego.canta.ui.fl.successColor
import io.github.samolego.canta.ui.fl.warningColor
import io.github.samolego.canta.util.currentTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.jetbrains.compose.resources.stringResource
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

@Composable
internal fun BugFeedbackScreen(
    platform: CantaPlatform,
    store: BugFeedbackStore,
    identityUserId: Long,
    onNavigateBack: () -> Unit,
) {
    var selectedIndex by rememberSaveable { mutableStateOf(BugFeedbackScope.ALL.ordinal) }
    var composing by rememberSaveable { mutableStateOf(false) }
    val submitted = stringResource(Res.string.bug_feedback_submitted)

    if (composing) {
        BugFeedbackForm(
            platform = platform,
            store = store,
            onClose = { composing = false },
            onSubmitted = {
                invalidateBugFeedback(identityUserId)
                selectedIndex = BugFeedbackScope.MINE.ordinal
                composing = false
                platform.showMessage(submitted)
            },
        )
    } else {
        val selected = BugFeedbackScope.entries[selectedIndex]
        // 切换分类会重建列表，滑块的动画要跨过列表的 key。
        val tabPosition by animateFloatAsState(selectedIndex.toFloat(), label = "feedback-tab")
        key(selected) {
            BugFeedbackList(
                store = store,
                selected = selected,
                tabPosition = tabPosition,
                identityUserId = identityUserId.takeIf { selected == BugFeedbackScope.MINE },
                onSelect = { selectedIndex = it.ordinal },
                onCompose = { composing = true },
                onNavigateBack = onNavigateBack,
            )
        }
    }
}

private data class BugFeedbackLoad(val before: String? = null, val serial: Int = 0)

@Serializable
private data class BugFeedbackSnapshot(
    val reports: List<BugFeedbackItem> = emptyList(),
    val nextBefore: String? = null,
    val at: Long = 0L,
)

private fun bugFeedbackCacheKey(identityUserId: Long?, scope: BugFeedbackScope): String =
    if (scope == BugFeedbackScope.MINE && (identityUserId ?: 0L) <= 0L) ""
    else "screen:bug_feedback:${identityUserId ?: 0}:${scope.query}"

private fun invalidateBugFeedback(identityUserId: Long?) {
    ScreenCache.remove(bugFeedbackCacheKey(identityUserId, BugFeedbackScope.MINE))
    ScreenCache.remove(bugFeedbackCacheKey(null, BugFeedbackScope.ALL))
    ScreenCache.remove(bugFeedbackCacheKey(null, BugFeedbackScope.FIXED))
}

@Composable
private fun BugFeedbackList(
    store: BugFeedbackStore,
    selected: BugFeedbackScope,
    tabPosition: Float,
    identityUserId: Long?,
    onSelect: (BugFeedbackScope) -> Unit,
    onCompose: () -> Unit,
    onNavigateBack: () -> Unit,
) {
    val cacheKey = bugFeedbackCacheKey(identityUserId, selected)
    val cached = remember(cacheKey) {
        ScreenCache.get<BugFeedbackSnapshot>(cacheKey)?.takeIf { pageSnapshotFresh(it.at) }
    }
    var reports by remember(cacheKey) { mutableStateOf(cached?.reports.orEmpty()) }
    var nextBefore by remember(cacheKey) { mutableStateOf(cached?.nextBefore) }
    var request by remember(cacheKey) { mutableStateOf(BugFeedbackLoad()) }
    var loading by remember(cacheKey) { mutableStateOf(cached == null) }
    var error by remember(cacheKey) { mutableStateOf<BugFeedbackError?>(null) }

    fun load(before: String? = null) {
        loading = true
        request = BugFeedbackLoad(before, request.serial + 1)
    }

    LaunchedEffect(store, request, identityUserId, selected) {
        val before = request.before
        if (before == null && request.serial == 0 && cached != null && pageSnapshotFresh(cached.at)) {
            loading = false
            return@LaunchedEffect
        }
        try {
            error = null
            val page = store.page(selected, before)
            reports = if (before == null) page.items else (reports + page.items).distinctBy { it.id }
            nextBefore = page.nextBefore
            // 只保存首屏和它的游标，翻页不续期，也不把整本历史塞进快照。
            if (before == null) ScreenCache.put(cacheKey, BugFeedbackSnapshot(reports, nextBefore, currentTimeMillis()))
        } catch (failure: BugFeedbackException) {
            error = failure.reason
        } finally {
            loading = false
        }
    }

    Scaffold(
        topBar = {
            Column {
                ScreenTopBar(
                    title = stringResource(Res.string.bug_feedback_title),
                    onNavigateBack = onNavigateBack,
                    actions = {
                        val refreshLabel = stringResource(Res.string.refresh)
                        IconButton(
                            onClick = { load() },
                            enabled = !loading,
                            modifier = Modifier.semantics { contentDescription = refreshLabel },
                        ) {
                            FlGlyphIcon(FlGlyphs.refresh)
                        }
                    },
                )
                FlSegmentedControl(
                    segments = listOf(
                        FlSegment(BugFeedbackScope.ALL.query, stringResource(Res.string.bug_feedback_tab_all)),
                        FlSegment(BugFeedbackScope.FIXED.query, stringResource(Res.string.bug_feedback_tab_fixed)),
                        FlSegment(BugFeedbackScope.MINE.query, stringResource(Res.string.bug_feedback_tab_mine)),
                    ),
                    selectedIndex = selected.ordinal,
                    position = tabPosition,
                    onSelect = { onSelect(BugFeedbackScope.entries[it]) },
                    insetHorizontal = AppCardInset,
                    verticalPadding = 4.dp,
                )
            }
        },
        floatingActionButton = {
            Button(
                onClick = onCompose,
                modifier = Modifier.heightIn(min = 48.dp),
                shape = CircleShape,
                elevation = ButtonDefaults.buttonElevation(defaultElevation = 4.dp),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
            ) {
                FlGlyphIcon(FlGlyphs.add, size = 20.dp, tint = MaterialTheme.colorScheme.onPrimary)
                Spacer(Modifier.width(5.dp))
                Text(
                    stringResource(Res.string.bug_feedback_new),
                    style = FlText.subheadline,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = AppCardInset, end = AppCardInset, top = 10.dp, bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(reports, key = { it.id }) { report -> BugFeedbackCard(report, store, selected == BugFeedbackScope.MINE, { invalidateBugFeedback(identityUserId); load() }) }
            item(key = "page-state") {
                val placement = if (reports.isEmpty()) Modifier.fillParentMaxHeight() else Modifier
                Column(
                    modifier = placement.fillMaxWidth().padding(vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
                ) {
                    val failure = error
                    when {
                        loading -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                        failure != null -> {
                            Text(stringResource(failure.message()), textAlign = TextAlign.Center)
                            TextButton(onClick = { load(request.before) }) {
                                Text(stringResource(Res.string.bug_feedback_retry))
                            }
                        }
                        reports.isEmpty() -> {
                            val (icon, emptyMessage) = when (selected) {
                                BugFeedbackScope.ALL -> FlGlyphs.requests to Res.string.bug_feedback_empty_all
                                BugFeedbackScope.FIXED -> FlGlyphs.checkCircle to Res.string.bug_feedback_empty_fixed
                                BugFeedbackScope.MINE -> FlGlyphs.edit to Res.string.bug_feedback_empty_mine
                            }
                            FlGlyphIcon(icon, size = 36.dp, tint = MaterialTheme.colorScheme.outline)
                            Text(
                                stringResource(emptyMessage),
                                style = FlText.subheadline,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                        nextBefore != null -> TextButton(onClick = { load(nextBefore) }) {
                            Text(stringResource(Res.string.bug_feedback_load_more))
                        }
                        else -> Unit
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalTime::class)
@Composable
private fun BugFeedbackCard(
    report: BugFeedbackItem,
    store: BugFeedbackStore,
    allowReply: Boolean,
    onRefresh: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var expanded by rememberSaveable(report.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var replyText by rememberSaveable(report.id) { mutableStateOf("") }
    var sendingReply by remember(report.id) { mutableStateOf(false) }
    var replyError by remember(report.id) { mutableStateOf<StringResource?>(null) }
    Column(
        modifier = Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(AppCardCorner))
            .background(FlSurfaceLevel.Card.colorOf(scheme))
            .animateContentSize()
            .padding(horizontal = 15.dp, vertical = 13.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Text(
                text = report.title,
                modifier = Modifier.weight(1f),
                style = FlText.callout,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
                maxLines = if (expanded) Int.MAX_VALUE else 1,
                overflow = TextOverflow.Ellipsis,
            )
            BugFeedbackStatusLabel(bugFeedbackBadge(report))
        }
        Text(
            text = report.body,
            style = FlText.subheadline,
            color = if (expanded) scheme.onSurface else scheme.onSurfaceVariant,
            maxLines = if (expanded) Int.MAX_VALUE else 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (expanded && report.images.isNotEmpty()) PostImageGrid(report.images)
        Row(
            modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (expanded) {
                    remember(report.createdAt) { bugFeedbackTime(report.createdAt) }
                } else {
                    relativeStampText(report.createdAt, zone = TimeZone.currentSystemDefault())
                },
                style = FlText.caption1,
                color = scheme.onSurfaceVariant,
            )
            if (!expanded && report.images.isNotEmpty()) {
                Spacer(Modifier.width(14.dp))
                Icon(
                    imageVector = Icons.Default.PhotoLibrary,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                    tint = scheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    stringResource(Res.string.bug_feedback_screenshot_count, report.images.size),
                    style = FlText.caption1,
                    color = scheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.weight(1f))
            ExpandIcon(expanded)
        }
        if (report.replies.isNotEmpty()) {
            HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.45f))
            val visibleReplies = if (expanded) report.replies else listOf(report.replies.last())
            visibleReplies.forEach { reply ->
                BugFeedbackReplyRow(
                    reply = reply,
                    onClick = if (!expanded && report.replies.size > 1) {
                        { expanded = true }
                    } else {
                        null
                    },
                )
            }
        }
        if (expanded && allowReply) {
            HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.45f))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicTextField(
                    value = replyText,
                    onValueChange = { if (it.length <= BUG_FEEDBACK_BODY_LIMIT) replyText = it },
                    modifier = Modifier.weight(1f),
                    enabled = !sendingReply,
                    singleLine = true,
                    cursorBrush = SolidColor(scheme.primary),
                    textStyle = FlText.subheadline.copy(color = scheme.onSurface),
                    decorationBox = { input ->
                        Box(
                            modifier = Modifier.fillMaxWidth()
                                .background(FlSurfaceLevel.Card.colorOf(scheme), RoundedCornerShape(10.dp))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                        ) {
                            if (replyText.isEmpty()) {
                                Text(
                                    stringResource(Res.string.bug_feedback_reply_placeholder),
                                    style = FlText.subheadline,
                                    color = scheme.onSurfaceVariant,
                                )
                            }
                            input()
                        }
                    },
                )
                TextButton(
                    enabled = replyText.isNotBlank() && !sendingReply,
                    onClick = {
                        val text = replyText.trim()
                        if (text.isBlank() || sendingReply) return@TextButton
                        sendingReply = true
                        replyError = null
                        scope.launch {
                            try {
                                store.reply(report.id, text)
                                replyText = ""
                                onRefresh()
                            } catch (failure: BugFeedbackException) {
                                replyError = failure.reason.message()
                            } finally {
                                sendingReply = false
                            }
                        }
                    },
                ) {
                    Text(stringResource(if (sendingReply) Res.string.bug_feedback_reply_sending else Res.string.bug_feedback_reply_send))
                }
            }
            replyError?.let { Text(stringResource(it), color = scheme.error, style = FlText.footnote) }
        }
    }
}

@OptIn(ExperimentalTime::class)
@Composable
private fun BugFeedbackReplyRow(reply: BugFeedbackReply, onClick: (() -> Unit)? = null) {
    val scheme = MaterialTheme.colorScheme
    val bubble = scheme.primaryContainer
    val bubbleText = scheme.onPrimaryContainer
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = reply.body,
            modifier = Modifier.weight(1f)
                .background(bubble.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp),
            style = FlText.subheadline,
            color = bubbleText,
        )
        Text(
            text = relativeStampText(reply.createdAt, zone = TimeZone.currentSystemDefault()),
            style = FlText.caption1,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

private enum class BugFeedbackBadge {
    PENDING, REPLIED, ACCEPTED, FIXED, REJECTED,
}

private fun bugFeedbackBadge(report: BugFeedbackItem): BugFeedbackBadge {
    if (report.status == BugFeedbackStatus.PENDING && report.replies.any { it.authorType == "admin" }) {
        return BugFeedbackBadge.REPLIED
    }
    return when (report.status) {
        BugFeedbackStatus.PENDING -> BugFeedbackBadge.PENDING
        BugFeedbackStatus.ACCEPTED -> BugFeedbackBadge.ACCEPTED
        BugFeedbackStatus.FIXED -> BugFeedbackBadge.FIXED
        BugFeedbackStatus.REJECTED -> BugFeedbackBadge.REJECTED
    }
}

@Composable
private fun BugFeedbackStatusLabel(status: BugFeedbackBadge) {
    val scheme = MaterialTheme.colorScheme
    val (label, tint) = when (status) {
        BugFeedbackBadge.PENDING -> Res.string.bug_feedback_status_pending to warningColor()
        BugFeedbackBadge.REPLIED -> Res.string.bug_feedback_status_replied to scheme.primary
        BugFeedbackBadge.ACCEPTED -> {
            val blue = if (scheme.isDark) FlPalette.dark else FlPalette.light
            Res.string.bug_feedback_status_accepted to blue.onPrimaryContainer
        }
        BugFeedbackBadge.FIXED -> Res.string.bug_feedback_status_fixed to successColor()
        BugFeedbackBadge.REJECTED -> Res.string.bug_feedback_status_rejected to scheme.onSurfaceVariant
    }
    Text(
        text = stringResource(label),
        modifier = Modifier.background(tint.copy(alpha = 0.10f), RoundedCornerShape(7.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        style = FlText.caption1,
        fontWeight = FontWeight.Medium,
        color = tint,
    )
}

@OptIn(ExperimentalTime::class)
private fun bugFeedbackTime(timestamp: String): String = runCatching {
    val local = Instant.parse(timestamp).toLocalDateTime(TimeZone.currentSystemDefault())
    local.toString().take(16).replace('T', ' ')
}.getOrDefault(timestamp)

private data class BugFeedbackDraft(val title: String, val body: String, val photos: List<ByteArray>)
private data class BugFeedbackAttempt(val draft: BugFeedbackDraft, val requestId: String)

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun BugFeedbackForm(
    platform: CantaPlatform,
    store: BugFeedbackStore,
    onClose: () -> Unit,
    onSubmitted: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var title by rememberSaveable { mutableStateOf("") }
    var body by rememberSaveable { mutableStateOf("") }
    var photos by remember { mutableStateOf(emptyList<ByteArray>()) }
    var attempt by remember { mutableStateOf<BugFeedbackAttempt?>(null) }
    var picking by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<StringResource?>(null) }
    val remaining = BUG_FEEDBACK_MAX_IMAGES - photos.size
    val close = { if (!submitting) onClose() }
    BackHandler(enabled = true) { close() }

    fun pickPhotos() {
        if (picking || submitting || remaining <= 0) return
        picking = true
        error = null
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                val picked = platform.pickFeedbackImages(remaining)
                val ready = withContext(Dispatchers.Default) {
                    picked.take(remaining).mapNotNull { bytes ->
                        if (bytes.size in 1..ImageBed.MAX_BYTES && ImageBed.isWebReadable(bytes)) bytes
                        else platform.compressImage(bytes, ImageBed.MAX_BYTES)?.takeIf {
                            it.size in 1..ImageBed.MAX_BYTES && ImageBed.isWebReadable(it)
                        }
                    }
                }
                photos = photos + ready
                error = when {
                    ready.size < minOf(picked.size, remaining) -> Res.string.bug_feedback_image_unreadable
                    picked.size > remaining -> Res.string.bug_feedback_image_limit
                    else -> null
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = Res.string.bug_feedback_image_unreadable
            } finally {
                picking = false
            }
        }
    }

    fun submit() {
        val draft = BugFeedbackDraft(title.trim(), body.trim(), photos)
        if (picking || submitting || draft.title.isBlank() || draft.body.isBlank()) return
        val submission = attempt?.takeIf { it.draft == draft } ?: BugFeedbackAttempt(draft, generateUuid())
        attempt = submission
        submitting = true
        error = null
        scope.launch {
            try {
                store.submit(submission.requestId, draft.title, draft.body, draft.photos)
                onSubmitted()
            } catch (failure: BugFeedbackException) {
                error = failure.reason.message(isSubmission = true)
            } finally {
                submitting = false
            }
        }
    }

    val scheme = MaterialTheme.colorScheme
    Scaffold(topBar = {
        ScreenTopBar(title = stringResource(Res.string.bug_feedback_new), onNavigateBack = close)
    }) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)
                .imePadding().padding(horizontal = AppCardInset),
        ) {
            Column(
                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    FlGlyphIcon(FlGlyphs.eye, size = 18.dp, tint = scheme.onSurfaceVariant)
                    Text(
                        stringResource(Res.string.bug_feedback_public_notice),
                        color = scheme.onSurfaceVariant,
                        style = FlText.footnote,
                    )
                }
                Column(
                    modifier = Modifier.fillMaxWidth()
                        .background(FlSurfaceLevel.Card.colorOf(scheme), RoundedCornerShape(AppCardCorner))
                        .padding(horizontal = 15.dp),
                ) {
                    BugFeedbackField(
                        value = title,
                        onValueChange = { if (it.length <= BUG_FEEDBACK_TITLE_LIMIT) title = it },
                        enabled = !submitting,
                        label = stringResource(Res.string.bug_feedback_report_title),
                        hint = stringResource(Res.string.bug_feedback_title_hint),
                        singleLine = true,
                    )
                    HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.45f))
                    BugFeedbackField(
                        value = body,
                        onValueChange = { if (it.length <= BUG_FEEDBACK_BODY_LIMIT) body = it },
                        enabled = !submitting,
                        label = stringResource(Res.string.bug_feedback_description),
                        hint = stringResource(Res.string.bug_feedback_body),
                        singleLine = false,
                    )
                }
                Text(
                    stringResource(Res.string.bug_feedback_attachment_count, photos.size, BUG_FEEDBACK_MAX_IMAGES),
                    style = FlText.subheadline,
                    fontWeight = FontWeight.SemiBold,
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (remaining > 0) {
                        item(key = "add") {
                            Column(
                                modifier = Modifier.width(76.dp).heightIn(min = 76.dp).clip(RoundedCornerShape(10.dp))
                                    .background(FlSurfaceLevel.Card.colorOf(scheme))
                                    .clickable(enabled = !submitting && !picking, onClick = ::pickPhotos),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                            ) {
                                if (picking) {
                                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                                } else {
                                    FlGlyphIcon(FlGlyphs.add, size = 24.dp, tint = scheme.primary)
                                }
                                Text(
                                    stringResource(Res.string.bug_feedback_add_images),
                                    style = FlText.caption1,
                                    color = scheme.primary,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                    items(photos.size) { index ->
                        BugFeedbackPhoto(photos[index], platform, enabled = !submitting && !picking) {
                            photos = photos.toMutableList().apply { removeAt(index) }
                            error = null
                        }
                    }
                }
            }
            error?.let {
                Text(stringResource(it), color = scheme.error, style = FlText.footnote)
            }
            Button(
                onClick = ::submit,
                modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp).heightIn(min = 48.dp),
                enabled = !submitting && !picking && title.isNotBlank() && body.isNotBlank(),
            ) {
                Text(stringResource(if (submitting) Res.string.bug_feedback_submitting else Res.string.bug_feedback_submit))
            }
        }
    }
}

@Composable
private fun BugFeedbackField(
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
    label: String,
    hint: String,
    singleLine: Boolean,
) {
    val scheme = MaterialTheme.colorScheme
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        enabled = enabled,
        singleLine = singleLine,
        minLines = if (singleLine) 1 else 5,
        maxLines = if (singleLine) 1 else 12,
        cursorBrush = SolidColor(scheme.primary),
        textStyle = FlText.callout.copy(color = scheme.onSurface),
        decorationBox = { input ->
            Column(Modifier.padding(vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(label, style = FlText.subheadline, fontWeight = FontWeight.SemiBold, color = scheme.onSurface)
                Box(Modifier.fillMaxWidth()) {
                    if (value.isEmpty()) Text(hint, style = FlText.callout, color = scheme.onSurfaceVariant)
                    input()
                }
            }
        },
    )
}

@Composable
private fun BugFeedbackPhoto(photo: ByteArray, platform: CantaPlatform, enabled: Boolean, onRemove: () -> Unit) {
    var bitmap by remember(photo) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(photo) {
        bitmap = withContext(Dispatchers.Default) {
            runCatching {
                val preview = platform.compressAvatar(photo, null, ImageBed.AVATAR_MAX_BYTES) ?: photo
                preview.decodeToImageBitmap()
            }.getOrNull()
        }
    }
    Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
        Box(Modifier.size(76.dp)) {
            bitmap?.let { Image(it, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            Surface(
                modifier = Modifier.align(Alignment.TopEnd),
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(bottomStart = 8.dp),
            ) {
                val removeLabel = stringResource(Res.string.bug_feedback_remove_image)
                IconButton(
                    onClick = onRemove,
                    enabled = enabled,
                    modifier = Modifier.size(40.dp).semantics { contentDescription = removeLabel },
                ) {
                    FlGlyphIcon(FlGlyphs.close, size = 16.dp)
                }
            }
        }
    }
}

private fun BugFeedbackError.message(isSubmission: Boolean = false): StringResource = when (this) {
    BugFeedbackError.IDENTITY -> Res.string.bug_feedback_identity_failed
    BugFeedbackError.FORBIDDEN -> Res.string.bug_feedback_forbidden
    BugFeedbackError.RATE_LIMITED -> Res.string.bug_feedback_rate_limited
    BugFeedbackError.CONFLICT -> Res.string.bug_feedback_conflict
    BugFeedbackError.IMAGE -> Res.string.bug_feedback_image_failed
    BugFeedbackError.SERVICE -> if (isSubmission) Res.string.bug_feedback_submit_failed else Res.string.bug_feedback_load_failed
}
