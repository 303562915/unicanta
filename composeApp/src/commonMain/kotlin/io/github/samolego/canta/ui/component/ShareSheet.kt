package io.github.samolego.canta.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.samolego.canta.data.cache.ScreenCache
import io.github.samolego.canta.data.community.Conversation
import io.github.samolego.canta.data.community.SocialRepository
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

/**
 * 分享面板里的一个渠道：一个圆形图标加一行小字。
 *
 * [onClick] 为 null 表示**占位渠道**——图标画出来，点了暂时没动作（后续再接线），
 * 对应抖音分享面板底部那一排「分享链接 / 保存 / 举报」之类。
 */
data class ShareSheetChannel(
    val key: String,
    val label: String,
    val icon: ImageVector,
    val onClick: (() -> Unit)? = null,
)

/** 会话列表的进程级快照：上一次列出来那一份，窗一开就满，网络回来再顶掉。 */
@Serializable
private data class ShareSheetTargetsSnapshot(val targets: List<Conversation>)

private fun forwardTargetsCacheKey(owner: String): String? =
    if (owner.isEmpty()) null else "screen:forwardtargets:$owner"

/**
 * 从底部弹出的分享面板（抖音式）：
 *
 * - 第一排横向渠道图标：复制 +（有后端时）发送到会话，点谁走谁；
 * - 第二排是 [extraChannels] 占位渠道，图标摆出来但暂时没有动作；
 * - 点「发送到会话」不在外面再弹一层，而是**就在这个面板里**切成会话列表，点一个直接发卡片。
 *
 * 所以分享的整条路是：点分享 → 底部面板（渠道 + 会话）→ 点会话发卡片，没有第二级弹窗。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareSheet(
    onDismiss: () -> Unit,
    copyLabel: String,
    onCopy: () -> Unit,
    /** 聊天后端；null 时不画「发送到会话」，只剩复制和占位渠道。 */
    repository: SocialRepository? = null,
    owner: String = "",
    /** 会话列表上方那一行摘要：分享的东西叫什么。 */
    preview: String = "",
    /** 发送成功那一下说什么。 */
    doneHint: String = "已分享",
    onSend: suspend (Conversation) -> Boolean = { false },
    /** 底部那排占位渠道（分享链接、保存、举报等），暂时无动作。 */
    extraChannels: List<ShareSheetChannel> = emptyList(),
) {
    var showConversations by remember { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        if (showConversations && repository != null) {
            ConversationPickerContent(
                repository = repository,
                owner = owner,
                preview = preview,
                doneHint = doneHint,
                onSend = onSend,
                onBack = { showConversations = false },
                onDone = onDismiss,
            )
        } else {
            ShareChannelsContent(
                copyLabel = copyLabel,
                onCopy = { onCopy(); onDismiss() },
                canSend = repository != null,
                onSendToConversation = { showConversations = true },
                extraChannels = extraChannels,
            )
        }
    }
}

/** 第一排渠道 + 底部占位渠道那一层。 */
@Composable
private fun ShareChannelsContent(
    copyLabel: String,
    onCopy: () -> Unit,
    canSend: Boolean,
    onSendToConversation: () -> Unit,
    extraChannels: List<ShareSheetChannel>,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, bottom = 28.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            ChannelCell(label = copyLabel, icon = Icons.Default.ContentCopy) { onCopy() }
            if (canSend) {
                ChannelCell(label = "发送到会话", icon = Icons.Outlined.ChatBubbleOutline) { onSendToConversation() }
            }
        }
        if (extraChannels.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.35f))
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                extraChannels.forEach { channel ->
                    ChannelCell(label = channel.label, icon = channel.icon, enabled = channel.onClick != null) {
                        channel.onClick?.invoke()
                    }
                }
            }
        }
    }
}

/** 一个渠道格子：圆底图标在上、标签在下。占位渠道淡一点、点不动。 */
@Composable
private fun ChannelCell(
    label: String,
    icon: ImageVector,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(scheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                modifier = Modifier.size(24.dp),
                tint = if (enabled) scheme.onSurface else scheme.onSurfaceVariant.copy(alpha = 0.5f),
            )
        }
        Text(
            text = label,
            fontSize = 11.sp,
            color = if (enabled) scheme.onSurfaceVariant else scheme.outline,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 面板内嵌的会话列表：点「发送到会话」之后这一层替换渠道那一层。 */
@Composable
private fun ConversationPickerContent(
    repository: SocialRepository,
    owner: String,
    preview: String,
    doneHint: String,
    onSend: suspend (Conversation) -> Boolean,
    onBack: () -> Unit,
    onDone: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val cacheKey = forwardTargetsCacheKey(owner)
    val cached = remember(owner) { cacheKey?.let { key -> ScreenCache.get<ShareSheetTargetsSnapshot>(key) } }
    var targets by remember(owner) { mutableStateOf(cached?.targets) }
    var busy by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf<String?>(null) }
    var loadError by remember(owner) { mutableStateOf<String?>(null) }

    LaunchedEffect(owner, repository) {
        if (owner.isEmpty()) {
            targets = emptyList()
            loadError = null
            return@LaunchedEffect
        }
        val result = runCatching { repository.conversationsFor(owner) }
        val failed = result.isFailure || repository.lastError != null || repository.lastFailureWasNetwork
        if (failed) {
            loadError = if (repository.lastFailureWasNetwork) "没连上后端，检查代理或网络" else "后端没有答上来"
            if (targets == null) targets = emptyList()
        } else {
            val fetched = result.getOrDefault(emptyList())
            targets = fetched
            loadError = null
            cacheKey?.let { key -> ScreenCache.put(key, ShareSheetTargetsSnapshot(fetched)) }
        }
    }

    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack, contentPadding = PaddingValues(0.dp)) {
                Text("‹ 返回", fontSize = 13.sp, color = scheme.primary)
            }
            Spacer(Modifier.weight(1f))
            Text(
                text = "发送到会话",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
            )
            Spacer(Modifier.weight(1f))
            // 右侧留一个占位，保持标题居中。
            Spacer(Modifier.width(48.dp))
        }
        Spacer(Modifier.height(2.dp))
        if (preview.isNotBlank()) {
            Text(
                text = preview,
                fontSize = 11.sp,
                color = scheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        loadError?.let { reason ->
            Spacer(Modifier.height(4.dp))
            Text(text = reason, fontSize = 10.sp, color = scheme.error)
        }
        if (hint != null) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = hint.orEmpty(),
                fontSize = 10.sp,
                color = if (hint == doneHint) scheme.primary else scheme.error,
            )
        }
        Spacer(Modifier.height(8.dp))
        val loaded = targets
        when {
            loaded == null -> Text("正在读取会话…", fontSize = 11.sp, color = scheme.onSurfaceVariant)
            loaded.isEmpty() -> if (loadError == null) {
                Text("还没有可以发送的会话", fontSize = 11.sp, color = scheme.onSurfaceVariant)
            }
            else -> LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp)) {
                items(loaded, key = { it.id }) { target ->
                    val label = if (target.isGroup) {
                        target.title.ifBlank { "群聊" }
                    } else {
                        target.title.ifBlank { target.peerName }.ifBlank { "会话" }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(enabled = !busy) {
                                if (busy) return@clickable
                                scope.launch {
                                    busy = true
                                    hint = null
                                    val ok = runCatching { onSend(target) }.getOrDefault(false)
                                    busy = false
                                    if (ok) {
                                        hint = doneHint
                                        onDone()
                                    } else {
                                        hint = "没发出去，检查代理后再试"
                                    }
                                }
                            }
                            .padding(horizontal = 6.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (target.isGroup) {
                            GroupAvatarView(name = label, avatarUrl = target.avatar, size = 32.dp)
                        } else {
                            PersonAvatar(
                                name = label,
                                owner = target.peer,
                                size = 32.dp,
                                background = scheme.primary.copy(alpha = 0.12f),
                                letterColor = scheme.primary,
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = label,
                            fontSize = 13.sp,
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}
