package io.github.samolego.canta.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.samolego.canta.data.cache.ScreenCache
import io.github.samolego.canta.data.community.Conversation
import io.github.samolego.canta.data.community.SocialRepository
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.ss_chat
import io.github.samolego.canta.generated.resources.ss_group
import io.github.samolego.canta.generated.resources.ss_no_recent
import io.github.samolego.canta.generated.resources.ss_send_failed
import org.jetbrains.compose.resources.stringResource

/**
 * 分享面板里的一个渠道：一个圆形图标加一行小字（抖音底部那一排操作）。
 *
 * [onClick] 为 null 表示**占位渠道**——图标画出来，点了暂时没动作（后续再接线），
 * 对应抖音分享面板底部那排「分享链接 / 保存 / 举报」之类。
 */
data class ShareSheetChannel(
    val key: String,
    val label: String,
    val icon: ImageVector,
    val onClick: (() -> Unit)? = null,
)

/** 最近会话的进程级快照：窗一开就满，网络回来再顶掉。 */
@Serializable
private data class ShareTargetsSnapshot(val targets: List<Conversation>)

private fun shareTargetsCacheKey(owner: String): String? =
    if (owner.isEmpty()) null else "screen:sharetargets:$owner"

/**
 * 从底部弹出的分享面板（抖音式）：
 *
 * - 第一行横着排**最近聊天的人 / 群**（头像 + 名字），点头像直接把卡片发过去，不经过任何按钮；
 * - 下面隔一条线，第二行是「复制」和 [extraChannels] 那排操作渠道。
 *
 * 所以分享的整条路是：点分享 → 底部面板 → 点一个头像发卡片，或者点「复制」复制走。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareSheet(
    onDismiss: () -> Unit,
    copyLabel: String,
    onCopy: () -> Unit,
    /** 聊天后端；null 时不画最近会话那一行，只剩复制和占位渠道。 */
    repository: SocialRepository? = null,
    owner: String = "",
    /** 发送成功那一下说什么。 */
    doneHint: String = "",
    onSend: suspend (Conversation) -> Boolean = { false },
    /** 底部那排占位渠道（分享链接、保存、举报等），暂时无动作。 */
    extraChannels: List<ShareSheetChannel> = emptyList(),
) {
    val scheme = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, bottom = 28.dp),
        ) {
            if (repository != null && owner.isNotEmpty()) {
                RecentConversationsRow(
                    repository = repository,
                    owner = owner,
                    doneHint = doneHint,
                    onSend = onSend,
                    onDone = onDismiss,
                )
                Spacer(Modifier.height(12.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(scheme.outlineVariant.copy(alpha = 0.35f)),
                )
                Spacer(Modifier.height(12.dp))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                ChannelCell(label = copyLabel, icon = Icons.Default.ContentCopy) {
                    onCopy()
                    onDismiss()
                }
                extraChannels.forEach { channel ->
                    ChannelCell(label = channel.label, icon = channel.icon, enabled = channel.onClick != null) {
                        channel.onClick?.invoke()
                    }
                }
            }
        }
    }
}

/**
 * 第一行：最近聊天的人 / 群横着排，头像在上、名字在下，点一下直接发卡片。
 *
 * 「最近」就是 [SocialRepository.conversationsFor] 的顺序（置顶优先，再按最后一条消息），
 * 全量横排，横向滑动加载更多。
 */
@Composable
private fun RecentConversationsRow(
    repository: SocialRepository,
    owner: String,
    doneHint: String,
    onSend: suspend (Conversation) -> Boolean,
    onDone: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val cacheKey = shareTargetsCacheKey(owner)
    val cached = remember(owner) { cacheKey?.let { key -> ScreenCache.get<ShareTargetsSnapshot>(key) } }
    var targets by remember(owner) { mutableStateOf(cached?.targets) }
    var busy by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(owner, repository) {
        if (owner.isEmpty()) {
            targets = emptyList()
            return@LaunchedEffect
        }
        val result = runCatching { repository.conversationsFor(owner) }
        val failed = result.isFailure || repository.lastError != null || repository.lastFailureWasNetwork
        if (failed) {
            if (targets == null) targets = emptyList()
        } else {
            val fetched = result.getOrDefault(emptyList())
            targets = fetched
            cacheKey?.let { key -> ScreenCache.put(key, ShareTargetsSnapshot(fetched)) }
        }
    }

    // 全量横排，`LazyRow` 本身懒加载：滑动时才组合后面的头像，所以天然就是「滑动加载更多」。
    val recent = targets ?: emptyList()
    Column {
        if (recent.isEmpty()) {
            Text(
                text = stringResource(Res.string.ss_no_recent),
                fontSize = 11.sp,
                color = scheme.onSurfaceVariant,
            )
        } else {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(recent, key = { it.id }) { target ->
                    val label = if (target.isGroup) {
                        target.title.ifBlank { stringResource(Res.string.ss_group) }
                    } else {
                        target.title.ifBlank { target.peerName }.ifBlank { stringResource(Res.string.ss_chat) }
                    }
                    // 点进去之后在协程里回填提示，那里读不了 stringResource，先取好。
                    val sendFailed = stringResource(Res.string.ss_send_failed)
                    Column(
                        modifier = Modifier
                            .width(56.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = !busy, role = Role.Button) {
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
                                        hint = sendFailed
                                    }
                                }
                            }
                            .padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        if (target.isGroup) {
                            GroupAvatarView(
                                name = label,
                                avatarUrl = target.avatar,
                                size = 48.dp,
                            )
                        } else {
                            PersonAvatar(
                                name = label,
                                owner = target.peer,
                                size = 48.dp,
                                background = scheme.primary.copy(alpha = 0.12f),
                                letterColor = scheme.primary,
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = label,
                            fontSize = 11.sp,
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        if (hint != null) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = hint.orEmpty(),
                fontSize = 10.sp,
                color = if (hint == doneHint) scheme.primary else scheme.error,
            )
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
