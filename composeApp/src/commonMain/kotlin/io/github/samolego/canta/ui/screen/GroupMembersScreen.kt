package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.samolego.canta.data.cache.ScreenCache
import io.github.samolego.canta.data.community.AiSender
import io.github.samolego.canta.data.community.ConversationDetail
import io.github.samolego.canta.data.community.ConversationMember
import io.github.samolego.canta.data.community.SocialRepository
import io.github.samolego.canta.ui.component.AuthorLabel
import io.github.samolego.canta.ui.component.CantaDialog
import io.github.samolego.canta.ui.component.PersonAvatar
import io.github.samolego.canta.ui.fl.FlBarButton
import io.github.samolego.canta.ui.fl.FlGlyphIcon
import io.github.samolego.canta.ui.fl.FlGlyphs
import io.github.samolego.canta.ui.fl.FlText
import kotlinx.coroutines.launch
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.cancel
import io.github.samolego.canta.generated.resources.gm_back
import io.github.samolego.canta.generated.resources.gm_kick
import io.github.samolego.canta.generated.resources.gm_kick_body
import io.github.samolego.canta.generated.resources.gm_kick_title
import io.github.samolego.canta.generated.resources.gm_loaded
import io.github.samolego.canta.generated.resources.gm_loading
import io.github.samolego.canta.generated.resources.gm_missing
import io.github.samolego.canta.generated.resources.gm_no_match
import io.github.samolego.canta.generated.resources.gm_none
import io.github.samolego.canta.generated.resources.gm_owner_only
import io.github.samolego.canta.generated.resources.gm_owner_tag
import io.github.samolego.canta.generated.resources.gm_remove
import io.github.samolego.canta.generated.resources.gm_remove_failed
import io.github.samolego.canta.generated.resources.gm_search
import io.github.samolego.canta.generated.resources.gm_section_admins
import io.github.samolego.canta.generated.resources.gm_section_members
import io.github.samolego.canta.generated.resources.gm_title
import io.github.samolego.canta.generated.resources.gm_title_count
import io.github.samolego.canta.generated.resources.gm_working
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun GroupMembersScreen(
    repository: SocialRepository,
    owner: String,
    conversationId: Long,
    onNavigateBack: () -> Unit,
    onOpenProfile: (String) -> Unit,
    onMessage: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val txtRemoveFailed = stringResource(Res.string.gm_remove_failed)
    var detail by remember(owner, conversationId) { mutableStateOf<ConversationDetail?>(null) }
    var loadError by remember(owner, conversationId) { mutableStateOf<String?>(null) }
    var query by rememberSaveable(conversationId) { mutableStateOf("") }
    var reloads by remember(owner, conversationId) { mutableStateOf(0) }
    var kickTarget by remember(owner, conversationId) { mutableStateOf<ConversationMember?>(null) }
    var kicking by remember(owner, conversationId) { mutableStateOf(false) }

    val gmMissing = stringResource(Res.string.gm_missing)
    val gmOwnerOnly = stringResource(Res.string.gm_owner_only)
    LaunchedEffect(owner, conversationId, reloads) {
        if (conversationId <= 0L) {
            loadError = gmMissing
            return@LaunchedEffect
        }
        if (owner.isEmpty()) return@LaunchedEffect
        val loaded = repository.conversationDetail(owner, conversationId)
        val failure = repository.lastError
        // 从聊天或直接进入也要验证群主身份，验证前不从缓存展示任何成员数据。
        if (loaded != null) {
            detail = loaded.takeIf { it.isOwner(owner) }
            loadError = if (detail == null) gmOwnerOnly else null
        } else if (failure != null) {
            loadError = failure
        } else {
            detail = null
            loadError = gmMissing
        }
    }

    val current = detail?.takeIf { it.isOwner(owner) }
    Column(
        modifier = Modifier.fillMaxSize().background(colors.surfaceContainerLowest)
            .statusBarsPadding().navigationBarsPadding().imePadding(),
    ) {
        Box(modifier = Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 16.dp)) {
            FlBarButton(
                glyph = FlGlyphs.arrowBack,
                contentDescription = stringResource(Res.string.gm_back),
                onClick = onNavigateBack,
                filled = false,
                modifier = Modifier.align(Alignment.CenterStart),
            )
            Text(
                text = if (current == null) {
                stringResource(Res.string.gm_title)
            } else {
                stringResource(Res.string.gm_title_count, current.memberTotal)
            },
                style = FlText.headline,
                color = colors.onSurface,
                modifier = Modifier.align(Alignment.Center),
            )
        }
        if (current == null) {
            MemberListNote(loadError ?: stringResource(Res.string.gm_loading))
        } else {
            val needle = query.trim()
            val (owners, members) = remember(current.members, current.createdBy, needle) {
                current.members.asSequence()
                    .filter { member ->
                        member.label.contains(needle, ignoreCase = true) ||
                            member.owner.contains(needle, ignoreCase = true)
                    }
                    .partition { it.owner == current.createdBy }
            }
            MemberSearchField(query = query, onQueryChange = { query = it })
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp),
            ) {
                if (current.memberTotal > current.members.size) {
                    item(key = "list-coverage") { MemberListNote(
                        stringResource(Res.string.gm_loaded, current.members.size, current.memberTotal),
                    ) }
                }
                if (owners.isNotEmpty() || needle.isEmpty()) {
                    item(key = "management-section") { MemberSectionTitle(stringResource(Res.string.gm_section_admins)) }
                    items(owners, key = { "member:${it.owner}" }) { member ->
                        GroupMemberRow(member, onOpenProfile, isGroupOwner = true)
                    }
                }
                if (members.isNotEmpty() || needle.isEmpty()) {
                    item(key = "members-section") { MemberSectionTitle(stringResource(Res.string.gm_section_members)) }
                    items(members, key = { "member:${it.owner}" }) { member ->
                        GroupMemberRow(member, onOpenProfile, onKick = { kickTarget = member })
                    }
                }
                if (owners.isEmpty() && members.isEmpty()) {
                    item(key = "empty") {
                        MemberListNote(
                    if (needle.isEmpty()) {
                        stringResource(Res.string.gm_none)
                    } else {
                        stringResource(Res.string.gm_no_match)
                    },
                )
                    }
                }
            }
        }
    }

    val target = kickTarget
    if (current != null && target != null) {
        KickGroupMemberDialog(
            target = target,
            busy = kicking,
            onDismiss = { kickTarget = null },
            onConfirm = {
                kicking = true
                scope.launch {
                    val ok = repository.kickMember(owner, conversationId, target.owner)
                    kicking = false
                    kickTarget = null
                    if (ok) {
                        detail = current.copy(
                            members = current.members.filterNot { it.owner == target.owner },
                            memberCount = (current.memberTotal - 1).coerceAtLeast(0),
                        )
                        ScreenCache.remove(groupSettingsCacheKey(conversationId))
                        reloads++
                    } else {
                        onMessage(txtRemoveFailed)
                    }
                }
            },
        )
    }
}

@Composable
private fun MemberSearchField(query: String, onQueryChange: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    BasicTextField(
        value = query,
        onValueChange = onQueryChange,
        singleLine = true,
        textStyle = FlText.subheadline.copy(color = colors.onSurface),
        cursorBrush = SolidColor(colors.primary),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        decorationBox = { inner ->
            Row(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                    .background(colors.surfaceContainerHigh).padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FlGlyphIcon(glyph = FlGlyphs.search, size = 18.dp, tint = colors.onSurfaceVariant)
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) {
                    Text(
                        stringResource(Res.string.gm_search),
                        style = FlText.subheadline,
                        color = colors.onSurfaceVariant,
                    )
                }
                    inner()
                }
            }
        },
    )
}

@Composable
private fun MemberSectionTitle(title: String) {
    Text(
        text = title,
        style = FlText.footnote,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
    )
}

@Composable
private fun MemberListNote(text: String) {
    Text(
        text = text,
        style = FlText.footnote,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
    )
}

@Composable
private fun GroupMemberRow(
    member: ConversationMember,
    onOpenProfile: (String) -> Unit,
    isGroupOwner: Boolean = false,
    onKick: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val actions = if (member.owner == AiSender) Modifier else Modifier.combinedClickable(
        onClick = { onOpenProfile(member.owner) },
        onLongClickLabel = if (onKick != null) stringResource(Res.string.gm_kick) else null,
        onLongClick = onKick,
    )
    Row(
        modifier = Modifier.fillMaxWidth().then(actions).padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PersonAvatar(
            name = member.label,
            owner = member.owner,
            size = 44.dp,
            background = colors.primary.copy(alpha = 0.12f),
            letterColor = colors.primary,
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            AuthorLabel(name = member.label, style = FlText.subheadline, color = colors.onSurface, maxLines = 1)
        }
        if (isGroupOwner) {
            Spacer(Modifier.width(8.dp))
            Text(
                        stringResource(Res.string.gm_owner_tag),
                        style = FlText.caption2,
                        color = colors.onSurfaceVariant,
                    )
        }
    }
}

@Composable
internal fun KickGroupMemberDialog(
    target: ConversationMember,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    CantaDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = stringResource(Res.string.gm_kick_title),
        buttons = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(Res.string.cancel)) }
            TextButton(onClick = onConfirm, enabled = !busy) {
            Text(stringResource(if (busy) Res.string.gm_working else Res.string.gm_remove))
        }
        },
    ) {
        Text(
            text = stringResource(Res.string.gm_kick_body, target.label),
            fontSize = 13.sp,
            lineHeight = 19.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
