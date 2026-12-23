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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.samolego.canta.data.cache.ScreenCache
import kotlinx.serialization.Serializable
import io.github.samolego.canta.data.community.DescriptionFix
import io.github.samolego.canta.data.community.PlanRepository
import io.github.samolego.canta.ui.component.PersonAvatar
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.ui.component.avatarColorOf
import io.github.samolego.canta.ui.component.relativeStampText
import io.github.samolego.canta.ui.component.text.UrlText
import io.github.samolego.canta.ui.fl.FlBarButton
import io.github.samolego.canta.ui.fl.FlGlyphs
import io.github.samolego.canta.ui.fl.FlSurfaceLevel
import io.github.samolego.canta.ui.fl.FlText
import io.github.samolego.canta.ui.fl.colorOf
import io.github.samolego.canta.util.IdentitySetup
import kotlinx.coroutines.launch
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.cancel
import io.github.samolego.canta.generated.resources.df_agree
import io.github.samolego.canta.generated.resources.df_agreed
import io.github.samolego.canta.generated.resources.df_agrees
import io.github.samolego.canta.generated.resources.df_anon
import io.github.samolego.canta.generated.resources.df_applied
import io.github.samolego.canta.generated.resources.df_backend_none
import io.github.samolego.canta.generated.resources.df_check_network
import io.github.samolego.canta.generated.resources.df_delete
import io.github.samolego.canta.generated.resources.df_delete_confirm_body
import io.github.samolego.canta.generated.resources.df_delete_confirm_title
import io.github.samolego.canta.generated.resources.df_delete_failed
import io.github.samolego.canta.generated.resources.df_deleted
import io.github.samolego.canta.generated.resources.df_deleting
import io.github.samolego.canta.generated.resources.df_disagree
import io.github.samolego.canta.generated.resources.df_disagreed
import io.github.samolego.canta.generated.resources.df_disagrees
import io.github.samolego.canta.generated.resources.df_edit_mine
import io.github.samolego.canta.generated.resources.df_enough_low_share
import io.github.samolego.canta.generated.resources.df_fix_by
import io.github.samolego.canta.generated.resources.df_history
import io.github.samolego.canta.generated.resources.df_live
import io.github.samolego.canta.generated.resources.df_missing
import io.github.samolego.canta.generated.resources.df_mine
import io.github.samolego.canta.generated.resources.df_no_desc
import io.github.samolego.canta.generated.resources.df_none
import io.github.samolego.canta.generated.resources.df_note_label
import io.github.samolego.canta.generated.resources.df_offline_latest
import io.github.samolego.canta.generated.resources.df_offline_send
import io.github.samolego.canta.generated.resources.df_overwrite
import io.github.samolego.canta.generated.resources.df_prompt
import io.github.samolego.canta.generated.resources.df_refresh
import io.github.samolego.canta.generated.resources.df_refresh_failed
import io.github.samolego.canta.generated.resources.df_rule
import io.github.samolego.canta.generated.resources.df_send_failed
import io.github.samolego.canta.generated.resources.df_sending
import io.github.samolego.canta.generated.resources.df_share_now
import io.github.samolego.canta.generated.resources.df_showing_community
import io.github.samolego.canta.generated.resources.df_showing_official
import io.github.samolego.canta.generated.resources.df_submit
import io.github.samolego.canta.generated.resources.df_title
import io.github.samolego.canta.generated.resources.df_update
import io.github.samolego.canta.generated.resources.df_votable
import io.github.samolego.canta.generated.resources.df_vote_failed
import io.github.samolego.canta.generated.resources.df_wait_settle
import io.github.samolego.canta.generated.resources.df_why
import io.github.samolego.canta.generated.resources.df_withdraw_edit
import io.github.samolego.canta.generated.resources.df_withdraw_failed
import io.github.samolego.canta.generated.resources.df_withdrawn
import io.github.samolego.canta.generated.resources.df_write
import org.jetbrains.compose.resources.stringResource

/** Green for "这条修正说得对", the same pass colour the vote bar uses. */
private val FIX_AGREE = Color(0xFF2FA84F)

/** Grey-red for "这条修正不对"; quieter than [FIX_AGREE], because a rejected rewrite is not a fault. */
private val FIX_DISAGREE = Color(0xFFC0564C)

/**
 * 这一页上一次画出来的那份修正历史。
 *
 * 只存列表：上面「现在显示」那张卡片、下面每条票数、以及「我提交的那条」，都是从这一份列表里
 * 算出来的（`applied` / `mine` / `share` 都在 [DescriptionFix] 自己身上），一份列表就够画一屏。
 * 不放 `MutableState`、输入框里写到一半的字——那是这一页的执行状态，不是后端数据。
 */
@Serializable
private data class DescriptionFixSnapshot(val fixes: List<DescriptionFix>)

/** 这一屏在进程缓存里的槽位；按包名分份，不同应用的修正历史绝不能互相串。 */
private fun descriptionFixCacheKey(packageName: String) = "screen:descfix:$packageName"

/**
 * The corrected descriptions of one app: what people proposed, how the votes stand, and the two
 * numbers a rewrite has to reach before the app page shows it instead of the published line.
 *
 * The page is a page rather than a dialog because it is a list that grows: the history of a popular
 * package is worth scrolling, and a sheet tall enough to hold it would be a page anyway.
 *
 * Nothing is read from or written to this phone: the corrections live on the backend, keyed by
 * package, and an install only appears here as the identity that filed and voted.
 */
@Composable
fun DescriptionFixScreen(
    packageName: String,
    appName: String,
    /** The line the app page shows today, from the bundled bloat list. */
    publishedDescription: String,
    repository: PlanRepository?,
    /** How this install signs what it files. */
    author: String = "",
    /** This install's identity number: what "my rewrite" and one vote per identity are keyed on. */
    authorId: String = "",
    /** 名字与头像设过了没有：没设过这一页只读，发不了新修正（见 [IdentitySetup]）。 */
    setupGate: IdentitySetup = IdentitySetup.UNSET,
    onNavigateBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    // 下面这些提示在回调 / 协程里赋值，那里读不了 stringResource，先在这里取好。
    val txtOfflineLatest = stringResource(Res.string.df_offline_latest)
    val txtOfflineSend = stringResource(Res.string.df_offline_send)
    val txtSendFailed = stringResource(Res.string.df_send_failed)
    val txtCheckNetwork = stringResource(Res.string.df_check_network)
    val txtVoteFailed = stringResource(Res.string.df_vote_failed)
    val txtDeleteFailed = stringResource(Res.string.df_delete_failed)
    val txtWithdrawFailed = stringResource(Res.string.df_withdraw_failed)
    val txtDeleted = stringResource(Res.string.df_deleted)
    val txtWithdrawn = stringResource(Res.string.df_withdrawn)
    val scheme = MaterialTheme.colorScheme
    // 这个应用上一次画出来的那份历史（进程级，见 [ScreenCache]）：有它就先画它，`loading` 直接是
    // false，于是进页面不再先闪一下「…」。每次被导航进来都是新的 Composable，`remember` 跟着一起
    // 没了，所以快照得放在进程里。
    val cacheKey = descriptionFixCacheKey(packageName)
    // 没有后端时不用缓存：这一屏的每一条都来自后端，没有后端就没有东西可对。
    val cached = remember(packageName, repository) {
        if (repository == null) null else ScreenCache.get<DescriptionFixSnapshot>(cacheKey)
    }
    val listState = rememberLazyListState()
    var fixes by remember(packageName) { mutableStateOf(cached?.fixes.orEmpty()) }
    var loading by remember(packageName) { mutableStateOf(cached == null) }
    var reloads by remember { mutableIntStateOf(0) }
    var body by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var votingId by remember { mutableStateOf(0L) }
    var deletingId by remember { mutableStateOf(0L) }
    var pendingDelete by remember { mutableStateOf<DescriptionFix?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(packageName, authorId, reloads) {
        // 只在没有东西可画的时候才点亮「…」：刷新和投票会重跑这个 effect，每次都转一圈的话，
        // 屏幕上明明有内容却又被换成一个省略号。
        if (fixes.isEmpty()) loading = true
        val fetched = repository?.descriptionFixes(packageName, authorId)
        if (fetched == null) {
            // 拉不到（没有后端、被拒、断网）：屏幕上那一份**不换**，缓存也不动。把整页换成
            // 「还没有人改过这条说明」等于把断网画成「数据被清空」。
            // `lastError` 在断网时是 null（那是"没答"不是"被拒"），所以两种情况分开说。
            loadError = repository?.lastError
                ?: if (repository?.lastFailureWasNetwork == true) txtOfflineLatest else null
        } else {
            fixes = fetched
            // A backend without the function is not a failure of the page: it simply has no corrections
            // to show, and `lastError` there is the function-missing message. Keep it as the hint.
            loadError = if (fetched.isEmpty()) repository?.lastError else null
            ScreenCache.put(cacheKey, DescriptionFixSnapshot(fetched))
        }
        loading = false
    }

    val applied = fixes.firstOrNull { it.applied }
    val mine = fixes.firstOrNull { it.authorId.isNotEmpty() && it.authorId == authorId && !it.applied }

    val submit: () -> Unit = {
        val text = body.trim()
        val why = note.trim()
        // 名字/头像没设完：发送键已经是灰的，这里再挡一次，并说清差哪一步。
        if (!setupGate.ready) {
            notice = setupGate.refusal
        } else if (text.length >= 4 && !sending) {
            scope.launch {
                sending = true
                info = null
                val id = repository?.addDescriptionFix(
                    packageName = packageName,
                    body = text,
                    note = why,
                    author = author.ifEmpty { "u-anon" },
                    authorId = authorId,
                )
                notice = when {
                    id != null -> {
                        body = ""
                        note = ""
                        null
                    }
                    repository == null -> txtOfflineSend
                    else -> txtSendFailed.replace("%1\$s", repository?.lastError ?: txtCheckNetwork)
                }
                sending = false
                if (id != null) reloads++
            }
        }
    }

    val vote: (DescriptionFix, Boolean) -> Unit = { fix, agree ->
        if (votingId == 0L) {
            scope.launch {
                votingId = fix.id
                val fresh = repository?.voteDescriptionFix(fix.id, authorId.ifEmpty { author }, agree)
                notice = if (fresh == null) {
                    txtVoteFailed.replace("%1\$s", repository?.lastError ?: txtCheckNetwork)
                } else {
                    null
                }
                votingId = 0L
                if (fresh != null) reloads++
            }
        }
    }

    /**
     * 删掉自己的一条修正；[reedit] 为 true 时同时把原文放回编辑器（撤回并编辑）。
     * 只在后端确认删掉后才清列表、回填文字：失败时那条修正还在，别让界面先替它消失。
     */
    val remove: (DescriptionFix, Boolean) -> Unit = { fix, reedit ->
        if (fix.id > 0L && deletingId == 0L) {
            scope.launch {
                deletingId = fix.id
                val ok = repository?.deleteDescriptionFix(fix.id) == true
                if (ok) {
                    val remaining = fixes.filterNot { it.id == fix.id }
                    fixes = remaining
                    if (repository != null) {
                        ScreenCache.put(cacheKey, DescriptionFixSnapshot(remaining))
                    }
                    // 应用详情页首屏有单独的进程暖缓存与落盘快照；删掉后一起作废，返回时才会重拉。
                    forgetAppDetailFixes(packageName)
                    notice = null
                    if (reedit) {
                        body = fix.body
                        note = fix.note
                        info = txtWithdrawn
                        listState.animateScrollToItem(2)
                    } else {
                        info = txtDeleted
                    }
                    reloads++
                } else {
                    info = null
                    notice = (if (reedit) txtWithdrawFailed else txtDeleteFailed)
                        .replace("%1\$s", repository?.lastError ?: txtCheckNetwork)
                }
                deletingId = 0L
            }
        }
    }

    Scaffold(
        topBar = {
            ScreenTopBar(
                onNavigateBack = onNavigateBack,
                title = stringResource(Res.string.df_title),
                actions = {
                    FlBarButton(
                        glyph = FlGlyphs.refresh,
                        contentDescription = stringResource(Res.string.df_refresh),
                        onClick = { reloads++ },
                        iconSize = 20.dp,
                        filled = false,
                    )
                },
            )
        },
    ) { padding ->
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                // What the page shows today: the accepted rewrite when there is one, the published
                // line otherwise. Naming the source is what keeps "这是谁写的" answerable.
                Card {
                    Text(
                        text = if (applied != null) stringResource(Res.string.df_showing_community) else stringResource(Res.string.df_showing_official),
                        style = FlText.caption2.copy(fontWeight = FlText.emphasized),
                        color = if (applied != null) scheme.primary else scheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(4.dp))
                    val shown = applied?.body?.takeIf { it.isNotBlank() }
                        ?: publishedDescription.takeIf { it.isNotBlank() }
                    if (shown != null) {
                        UrlText(text = shown, style = FlText.footnote)
                    } else {
                        Text(
                            text = stringResource(Res.string.df_no_desc),
                            style = FlText.footnote,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                    applied?.let { fix ->
                        Spacer(Modifier.height(5.dp))
                        Text(
                            text = stringResource(
                    Res.string.df_fix_by,
                    fix.author.ifEmpty { stringResource(Res.string.df_anon) },
                    fix.agrees,
                    fix.votes,
                ),
                            style = FlText.caption2,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
            }

            item {
                Text(
                    stringResource(
                        Res.string.df_rule,
                        DescriptionFix.VOTES_NEEDED,
                        (DescriptionFix.SHARE_NEEDED * 100).toInt(),
                    ),
                    style = FlText.caption2,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }

            item {
                Card {
                    Text(
                        text = stringResource(if (mine != null) Res.string.df_edit_mine else Res.string.df_write),
                        style = FlText.caption1.copy(fontWeight = FlText.emphasized),
                        color = scheme.onSurface,
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = body,
                        onValueChange = { body = it.take(4000) },
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = FlText.footnote,
                        minLines = 3,
                        maxLines = 8,
                        placeholder = {
                            Text(
                                text = stringResource(Res.string.df_prompt, appName),
                                style = FlText.footnote,
                                color = scheme.outline,
                            )
                        },
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it.take(300) },
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = FlText.caption1,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        placeholder = {
                            Text(
                                text = stringResource(Res.string.df_note_label),
                                style = FlText.caption1,
                                color = scheme.outline,
                            )
                        },
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = when {
                                sending -> stringResource(Res.string.df_sending)
                                notice != null -> notice.orEmpty()
                                info != null -> info.orEmpty()
                                mine != null -> stringResource(Res.string.df_overwrite)
                                else -> stringResource(Res.string.df_votable)
                            },
                            style = FlText.caption2,
                            color = if (notice != null) scheme.error else scheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        val canSend = body.trim().length >= 4 && !sending && setupGate.ready
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(percent = 50))
                                .background(if (canSend) scheme.primary else scheme.surfaceContainerHighest)
                                .clickable(enabled = canSend, onClick = submit)
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                        ) {
                            Text(
                                text = stringResource(if (mine != null) Res.string.df_update else Res.string.df_submit),
                                style = FlText.footnote.copy(fontWeight = FlText.emphasized),
                                color = if (canSend) scheme.onPrimary else scheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            item {
                Text(
                    text = stringResource(Res.string.df_history, fixes.size),
                    style = FlText.headline,
                    color = scheme.onSurface,
                    modifier = Modifier.padding(start = 4.dp, top = 6.dp),
                )
            }

            when {
                // 只有在没有东西可画时才显示这行省略号：有缓存的情况下这一页从第一帧就是列表，
                // 刷新也只是列表上面的数字在变。
                loading && fixes.isEmpty() -> item {
                    Text(
                        text = "…",
                        style = FlText.footnote,
                        modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 8.dp),
                    )
                }

                fixes.isEmpty() -> item {
                    Text(
                        text = loadError?.let { stringResource(Res.string.df_backend_none, it) }
                            ?: stringResource(Res.string.df_none),
                        style = FlText.footnote,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp, top = 6.dp, bottom = 6.dp),
                    )
                }

                else -> {
                    // 这次刷新没成功：列表留着（它是上一次拉到的），只在上面加一行说明。整页换成
                    // 一句「还没有人改过」会把「没拉到」说成「没有」，那是两件事。
                    loadError?.let { reason ->
                        item {
                            Text(
                                text = stringResource(Res.string.df_refresh_failed, reason),
                                style = FlText.caption2,
                                color = scheme.error,
                                modifier = Modifier.padding(start = 4.dp, top = 2.dp),
                            )
                        }
                    }
                    items(fixes, key = { it.id }) { fix ->
                        FixCard(
                            fix = fix,
                            voting = votingId == fix.id,
                            canVote = authorId.isNotEmpty() || author.isNotEmpty(),
                            own = authorId.isNotEmpty() && fix.authorId == authorId,
                            deleting = deletingId == fix.id,
                            actionsEnabled = deletingId == 0L,
                            onVote = { agree -> vote(fix, agree) },
                            onDelete = { pendingDelete = fix },
                            onWithdrawEdit = { remove(fix, true) },
                        )
                    }
                }
            }
        }
    }

    pendingDelete?.let { fix ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(Res.string.df_delete_confirm_title)) },
            text = { Text(stringResource(Res.string.df_delete_confirm_body)) },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = null
                    remove(fix, false)
                }) {
                    Text(
                        text = stringResource(Res.string.df_delete),
                        color = scheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text(stringResource(Res.string.cancel))
                }
            },
        )
    }
}

/** One rewrite: who wrote it, what it says, and the two counts its fate is decided by. */
@Composable
private fun FixCard(
    fix: DescriptionFix,
    voting: Boolean,
    canVote: Boolean,
    own: Boolean,
    deleting: Boolean,
    actionsEnabled: Boolean,
    onVote: (Boolean) -> Unit,
    onDelete: () -> Unit,
    onWithdrawEdit: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PersonAvatar(
                name = fix.author.ifEmpty { "?" },
                owner = fix.authorId,
                size = 20.dp,
                background = avatarColorOf(fix.author),
                letterColor = Color.White,
            )
            Spacer(Modifier.width(7.dp))
            Text(
                text = fix.author.ifEmpty { stringResource(Res.string.df_anon) },
                style = FlText.caption1.copy(fontWeight = FlText.emphasized),
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = relativeStampText(fix.createdAt),
                style = FlText.caption2,
                color = scheme.outline,
                maxLines = 1,
            )
            Spacer(Modifier.weight(1f))
            if (own) {
                Text(
                    text = stringResource(Res.string.df_mine),
                    style = FlText.caption2.copy(fontWeight = FlText.emphasized),
                    color = scheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(percent = 50))
                        .background(scheme.primaryContainer)
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                )
                if (fix.applied) Spacer(Modifier.width(4.dp))
            }
            if (fix.applied) {
                Text(
                    text = stringResource(Res.string.df_applied),
                    style = FlText.caption2.copy(fontWeight = FlText.emphasized),
                    color = scheme.onPrimary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(percent = 50))
                        .background(FIX_AGREE)
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                )
            }
        }

        Spacer(Modifier.height(6.dp))
        UrlText(text = fix.body, style = FlText.subheadline)

        if (fix.note.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(Res.string.df_why, fix.note),
                style = FlText.caption2,
                color = scheme.onSurfaceVariant,
            )
        }

        Spacer(Modifier.height(8.dp))
        // The bar: share of agreeing votes, the same reading as the removal vote's green/red split.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(percent = 50))
                .background(scheme.surfaceContainerHighest),
        ) {
            if (fix.votes > 0) {
                if (fix.agrees > 0) {
                    Box(
                        modifier = Modifier
                            .height(6.dp)
                            .weight(fix.agrees.toFloat())
                            .background(FIX_AGREE),
                    )
                }
                if (fix.disagrees > 0) {
                    Box(
                        modifier = Modifier
                            .height(6.dp)
                            .weight(fix.disagrees.toFloat())
                            .background(FIX_DISAGREE),
                    )
                }
            }
        }

        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = buildString {
                    append(stringResource(Res.string.df_agrees, fix.agrees))
                    fix.share?.let { append(" · ${(it * 100).toInt()}%") }
                    append(" · ")
                    append(stringResource(Res.string.df_disagrees, fix.disagrees))
                },
                style = FlText.caption2,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = when {
                fix.applied -> stringResource(Res.string.df_live)
                fix.missingVotes > 0 -> stringResource(Res.string.df_missing, fix.missingVotes) +
                    ((fix.share?.let { stringResource(Res.string.df_share_now, (it * 100).toInt()) }) ?: "")
                (fix.share ?: 0f) < fix.shareNeeded ->
                    stringResource(Res.string.df_enough_low_share, ((fix.share ?: 0f) * 100).toInt()) +
                        "${(fix.shareNeeded * 100).toInt()}%"
                else -> stringResource(Res.string.df_wait_settle)
            },
            style = FlText.caption2,
            color = if (fix.applied) scheme.primary else scheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            VotePill(
                label = stringResource(if (fix.mine == true) Res.string.df_agreed else Res.string.df_agree),
                count = fix.agrees,
                selected = fix.mine == true,
                color = FIX_AGREE,
                enabled = canVote && !voting,
                onClick = { onVote(true) },
            )
            Spacer(Modifier.width(8.dp))
            VotePill(
                label = stringResource(if (fix.mine == false) Res.string.df_disagreed else Res.string.df_disagree),
                count = fix.disagrees,
                selected = fix.mine == false,
                color = FIX_DISAGREE,
                enabled = canVote && !voting,
                onClick = { onVote(false) },
            )
            Spacer(Modifier.weight(1f))
            if (voting) {
                Text(text = "…", style = FlText.caption2, color = scheme.onSurfaceVariant)
            }
        }

        if (own) {
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (deleting) {
                    Text(
                        text = stringResource(Res.string.df_deleting),
                        style = FlText.caption2,
                        color = scheme.onSurfaceVariant,
                    )
                } else {
                    FixAction(
                        label = stringResource(Res.string.df_withdraw_edit),
                        color = scheme.primary,
                        enabled = actionsEnabled,
                        onClick = onWithdrawEdit,
                    )
                    Spacer(Modifier.width(8.dp))
                    FixAction(
                        label = stringResource(Res.string.df_delete),
                        color = scheme.error,
                        enabled = actionsEnabled,
                        onClick = onDelete,
                    )
                }
            }
        }
    }
}

/** 自己那条修正上的小动作：撤回并编辑 / 删除。 */
@Composable
private fun FixAction(
    label: String,
    color: Color,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Text(
        text = label,
        style = FlText.caption1.copy(fontWeight = FlText.emphasized),
        color = if (enabled) color else scheme.onSurfaceVariant.copy(alpha = 0.5f),
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(FlSurfaceLevel.Page.raised.colorOf(scheme))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    )
}

/** One side of a rewrite's vote: filled once this install picked it, raised surface while not. */
@Composable
private fun VotePill(
    label: String,
    count: Int,
    selected: Boolean,
    color: Color,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(if (selected) color else FlSurfaceLevel.Page.raised.colorOf(scheme))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selected) {
            Text(
                text = "✓",
                fontSize = 11.sp,
                color = Color.White,
            )
            Spacer(Modifier.width(4.dp))
        }
        Text(
            text = "$label $count",
            style = FlText.caption1.copy(fontWeight = if (selected) FlText.emphasized else FontWeight.Normal),
            color = if (selected) Color.White else scheme.onSurface,
        )
    }
}

/** The block every section of this page sits on: one raised surface, 14 dp corners. */
@Composable
private fun Card(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(FlSurfaceLevel.Block.colorOf(MaterialTheme.colorScheme))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        content = content,
    )
}