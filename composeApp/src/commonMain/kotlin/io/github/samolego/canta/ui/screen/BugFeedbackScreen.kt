package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.data.community.BUG_FEEDBACK_BODY_LIMIT
import io.github.samolego.canta.data.community.BUG_FEEDBACK_MAX_IMAGES
import io.github.samolego.canta.data.community.BUG_FEEDBACK_TITLE_LIMIT
import io.github.samolego.canta.data.community.BugFeedbackError
import io.github.samolego.canta.data.community.BugFeedbackException
import io.github.samolego.canta.data.community.BugFeedbackItem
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
import io.github.samolego.canta.generated.resources.bug_feedback_report_title
import io.github.samolego.canta.generated.resources.bug_feedback_retry
import io.github.samolego.canta.generated.resources.bug_feedback_status_accepted
import io.github.samolego.canta.generated.resources.bug_feedback_status_fixed
import io.github.samolego.canta.generated.resources.bug_feedback_status_pending
import io.github.samolego.canta.generated.resources.bug_feedback_status_rejected
import io.github.samolego.canta.generated.resources.bug_feedback_submit
import io.github.samolego.canta.generated.resources.bug_feedback_submit_failed
import io.github.samolego.canta.generated.resources.bug_feedback_submitted
import io.github.samolego.canta.generated.resources.bug_feedback_submitting
import io.github.samolego.canta.generated.resources.bug_feedback_tab_all
import io.github.samolego.canta.generated.resources.bug_feedback_tab_fixed
import io.github.samolego.canta.generated.resources.bug_feedback_tab_mine
import io.github.samolego.canta.generated.resources.bug_feedback_title
import io.github.samolego.canta.generated.resources.refresh
import io.github.samolego.canta.ui.component.PostImageGrid
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.ui.fl.FlGlyphIcon
import io.github.samolego.canta.ui.fl.FlGlyphs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
                selectedIndex = BugFeedbackScope.MINE.ordinal
                composing = false
                platform.showMessage(submitted)
            },
        )
    } else {
        val selected = BugFeedbackScope.entries[selectedIndex]
        key(selected) {
            BugFeedbackList(
                store = store,
                selected = selected,
                identityUserId = identityUserId.takeIf { selected == BugFeedbackScope.MINE },
                onSelect = { selectedIndex = it.ordinal },
                onCompose = { composing = true },
                onNavigateBack = onNavigateBack,
            )
        }
    }
}

private data class BugFeedbackLoad(val before: String? = null, val serial: Int = 0)

@Composable
private fun BugFeedbackList(
    store: BugFeedbackStore,
    selected: BugFeedbackScope,
    identityUserId: Long?,
    onSelect: (BugFeedbackScope) -> Unit,
    onCompose: () -> Unit,
    onNavigateBack: () -> Unit,
) {
    var reports by remember(identityUserId) { mutableStateOf(emptyList<BugFeedbackItem>()) }
    var nextBefore by remember(identityUserId) { mutableStateOf<String?>(null) }
    var request by remember(identityUserId) { mutableStateOf(BugFeedbackLoad()) }
    var loading by remember(identityUserId) { mutableStateOf(true) }
    var error by remember(identityUserId) { mutableStateOf<BugFeedbackError?>(null) }

    fun load(before: String? = null) {
        loading = true
        request = BugFeedbackLoad(before, request.serial + 1)
    }

    LaunchedEffect(store, request, identityUserId) {
        try {
            error = null
            val before = request.before
            val page = store.page(selected, before)
            reports = if (before == null) page.items else (reports + page.items).distinctBy { it.id }
            nextBefore = page.nextBefore
        } catch (failure: BugFeedbackException) {
            error = failure.reason
        } finally {
            loading = false
        }
    }

    Scaffold(
        topBar = {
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
        },
        bottomBar = { BugFeedbackBottomBar(selected, onSelect) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "new") {
                Button(onClick = onCompose, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(Res.string.bug_feedback_new))
                }
            }
            items(reports, key = { it.id }) { report -> BugFeedbackCard(report) }
            item(key = "page-state") {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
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
                            val emptyMessage = when (selected) {
                                BugFeedbackScope.ALL -> Res.string.bug_feedback_empty_all
                                BugFeedbackScope.FIXED -> Res.string.bug_feedback_empty_fixed
                                BugFeedbackScope.MINE -> Res.string.bug_feedback_empty_mine
                            }
                            Text(stringResource(emptyMessage), color = MaterialTheme.colorScheme.onSurfaceVariant)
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

@Composable
private fun BugFeedbackBottomBar(selected: BugFeedbackScope, onSelect: (BugFeedbackScope) -> Unit) {
    Surface {
        Row(
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().selectableGroup()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (tab in BugFeedbackScope.entries) {
                val (glyph, label) = when (tab) {
                    BugFeedbackScope.ALL -> FlGlyphs.logs to Res.string.bug_feedback_tab_all
                    BugFeedbackScope.FIXED -> FlGlyphs.checkCircle to Res.string.bug_feedback_tab_fixed
                    BugFeedbackScope.MINE -> FlGlyphs.profiles to Res.string.bug_feedback_tab_mine
                }
                val active = selected == tab
                val foreground = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                Row(
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                        .selectable(selected = active, role = Role.Tab, onClick = { onSelect(tab) })
                        .padding(horizontal = 4.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
                ) {
                    FlGlyphIcon(glyph = glyph, size = 19.dp, tint = foreground)
                    Text(
                        text = stringResource(label),
                        color = foreground,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun BugFeedbackCard(report: BugFeedbackItem) {
    val scheme = MaterialTheme.colorScheme
    val (label, background, foreground) = when (report.status) {
        BugFeedbackStatus.PENDING -> Triple(Res.string.bug_feedback_status_pending, scheme.surfaceVariant, scheme.onSurfaceVariant)
        BugFeedbackStatus.ACCEPTED -> Triple(Res.string.bug_feedback_status_accepted, scheme.primaryContainer, scheme.onPrimaryContainer)
        BugFeedbackStatus.FIXED -> Triple(Res.string.bug_feedback_status_fixed, scheme.tertiaryContainer, scheme.onTertiaryContainer)
        BugFeedbackStatus.REJECTED -> Triple(Res.string.bug_feedback_status_rejected, scheme.secondaryContainer, scheme.onSecondaryContainer)
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Text(report.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Surface(color = background, contentColor = foreground, shape = RoundedCornerShape(8.dp)) {
                    Text(
                        stringResource(label),
                        Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
            Text(report.body, style = MaterialTheme.typography.bodyMedium)
            if (report.images.isNotEmpty()) PostImageGrid(report.images)
            Text(
                remember(report.createdAt) { bugFeedbackTime(report.createdAt) },
                color = scheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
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

    Scaffold(topBar = {
        ScreenTopBar(title = stringResource(Res.string.bug_feedback_new), onNavigateBack = close)
    }) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).imePadding()
                .verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(Res.string.bug_feedback_public_notice),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedTextField(
                value = title,
                onValueChange = { if (it.length <= BUG_FEEDBACK_TITLE_LIMIT) title = it },
                enabled = !submitting,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(Res.string.bug_feedback_report_title)) },
                singleLine = true,
            )
            OutlinedTextField(
                value = body,
                onValueChange = { if (it.length <= BUG_FEEDBACK_BODY_LIMIT) body = it },
                enabled = !submitting,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(Res.string.bug_feedback_body)) },
                minLines = 5,
                maxLines = 12,
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(Res.string.bug_feedback_attachment_count, photos.size, BUG_FEEDBACK_MAX_IMAGES),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                )
                TextButton(onClick = ::pickPhotos, enabled = !submitting && !picking && remaining > 0) {
                    Text(stringResource(Res.string.bug_feedback_add_images))
                }
            }
            if (photos.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(photos.size) { index ->
                        BugFeedbackPhoto(photos[index], platform, enabled = !submitting && !picking) {
                            photos = photos.toMutableList().apply { removeAt(index) }
                            error = null
                        }
                    }
                }
            }
            error?.let {
                Text(stringResource(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
            Button(
                onClick = ::submit,
                modifier = Modifier.fillMaxWidth(),
                enabled = !submitting && !picking && title.isNotBlank() && body.isNotBlank(),
            ) {
                Text(stringResource(if (submitting) Res.string.bug_feedback_submitting else Res.string.bug_feedback_submit))
            }
        }
    }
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
