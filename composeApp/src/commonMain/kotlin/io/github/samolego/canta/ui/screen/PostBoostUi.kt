package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Rocket
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.data.community.CommunityPost
import io.github.samolego.canta.data.community.PostBoost
import io.github.samolego.canta.data.community.PostComment
import io.github.samolego.canta.data.community.PostStore
import io.github.samolego.canta.data.community.PostThread
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.common_cancel
import io.github.samolego.canta.generated.resources.delete
import io.github.samolego.canta.generated.resources.posts_anon
import io.github.samolego.canta.generated.resources.posts_anon_short
import io.github.samolego.canta.generated.resources.posts_boost_add
import io.github.samolego.canta.generated.resources.posts_boost_collapse
import io.github.samolego.canta.generated.resources.posts_boost_delete_confirm_body
import io.github.samolego.canta.generated.resources.posts_boost_delete_confirm_title
import io.github.samolego.canta.generated.resources.posts_boost_expand
import io.github.samolego.canta.generated.resources.posts_boost_failed
import io.github.samolego.canta.generated.resources.posts_boost_group
import io.github.samolego.canta.generated.resources.posts_boost_remove
import io.github.samolego.canta.generated.resources.posts_boost_title
import io.github.samolego.canta.generated.resources.posts_boost_view
import io.github.samolego.canta.generated.resources.posts_reply
import io.github.samolego.canta.generated.resources.posts_reply_too_long
import io.github.samolego.canta.generated.resources.posts_unboost_failed
import io.github.samolego.canta.ui.component.AuthorLabel
import io.github.samolego.canta.ui.component.CantaDialog
import io.github.samolego.canta.ui.component.PostAvatar
import io.github.samolego.canta.ui.component.WIDE_DIALOG_WIDTH
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

internal data class PostBoostDialog(
    val commentId: Long? = null,
    val targetAuthor: String = "",
    val targetAuthorId: String = "",
    val boosts: List<PostBoost> = emptyList(),
)

@Composable
internal fun PostFloorActions(
    post: CommunityPost,
    comment: PostComment?,
    authorId: String,
    boosts: List<PostBoost>,
    onBoostDialog: (PostBoostDialog) -> Unit,
    onReply: () -> Unit,
    leading: @Composable () -> Unit,
    like: (@Composable () -> Unit)? = null,
    trailing: @Composable () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val visibleBoosts = remember(boosts) {
        boosts.filter { it.body.trim().isNotEmpty() }
    }
    val targetAuthor = comment?.author ?: post.author
    val targetAuthorId = comment?.authorId ?: post.authorId
    val canAddBoost =
        !post.locked &&
            authorId.isNotBlank() &&
            targetAuthorId.isNotBlank() &&
            authorId != targetAuthorId
    val replyLabel = stringResource(Res.string.posts_reply)
    val addLabel = stringResource(Res.string.posts_boost_add)
    val openAdd = {
        onBoostDialog(
            PostBoostDialog(
                commentId = comment?.id,
                targetAuthor = targetAuthor,
                targetAuthorId = targetAuthorId,
                boosts = emptyList(),
            ),
        )
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            leading()
            Spacer(modifier = Modifier.weight(1f))
            if (like != null) {
                Spacer(modifier = Modifier.width(8.dp))
                like()
            }
            if (!post.locked && authorId.isNotBlank()) {
                Spacer(modifier = Modifier.width(8.dp))
                PostFloorCircleButton(
                    label = replyLabel,
                    tint = scheme.onSurfaceVariant,
                    onClick = onReply,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Reply,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            if (visibleBoosts.isEmpty() && canAddBoost) {
                Spacer(modifier = Modifier.width(8.dp))
                PostFloorCircleButton(
                    label = addLabel,
                    tint = scheme.onSurfaceVariant,
                    onClick = openAdd,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Rocket,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            trailing()
        }
        if (visibleBoosts.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            PostBoostBubbles(
                boosts = visibleBoosts,
                canAdd = canAddBoost,
                onView = { groupBoosts ->
                    onBoostDialog(
                        PostBoostDialog(
                            commentId = comment?.id,
                            targetAuthor = targetAuthor,
                            targetAuthorId = targetAuthorId,
                            boosts = groupBoosts,
                        ),
                    )
                },
                onAdd = openAdd,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
internal fun PostBoostActions(
    dialog: PostBoostDialog,
    thread: PostThread,
    store: PostStore,
    author: String,
    authorId: String,
    platform: CantaPlatform,
    replyEditor: PostReplyEditor,
    onOpenProfile: ((String) -> Unit)?,
    onDialogChange: (PostBoostDialog?) -> Unit,
    onChanged: () -> Unit,
) {
    var busy by remember(dialog) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val tooLongMessage = stringResource(Res.string.posts_reply_too_long)
    val boostFailedMessage = stringResource(Res.string.posts_boost_failed)

    if (dialog.boosts.isEmpty()) {
        PostBoostInput(
            busy = busy,
            onDismiss = {
                if (!busy) onDialogChange(null)
            },
            onSend = { body ->
                if (!busy) {
                    busy = true
                    scope.launch {
                        val sent = store.boost(
                            postId = thread.post.id,
                            body = body,
                            author = author,
                            commentId = dialog.commentId,
                        )
                        busy = false
                        if (sent) {
                            onChanged()
                            onDialogChange(null)
                        } else {
                            platform.showMessage(store.reason ?: boostFailedMessage)
                        }
                    }
                }
            },
            onReply = { body ->
                val targetComment = dialog.commentId?.let { id ->
                    thread.comments.firstOrNull { it.id == id }
                }
                if (replyEditor.appendToDraft(targetComment, body)) {
                    onDialogChange(null)
                } else {
                    platform.showMessage(tooLongMessage)
                }
            },
        )
        return
    }

    var shownBoosts by remember(dialog) { mutableStateOf(dialog.boosts) }
    var pendingDelete by remember(dialog) { mutableStateOf<PostBoost?>(null) }
    var deleting by remember(dialog) { mutableStateOf(false) }
    val unboostFailedMessage = stringResource(Res.string.posts_unboost_failed)
    val targetComment = dialog.commentId?.let { id ->
        thread.comments.firstOrNull { it.id == id }
    }

    val pending = pendingDelete
    if (pending != null) {
        CantaDialog(
            onDismissRequest = { if (!deleting) pendingDelete = null },
            title = stringResource(Res.string.posts_boost_delete_confirm_title),
            dismissible = !deleting,
            buttons = {
                TextButton(
                    enabled = !deleting,
                    onClick = { pendingDelete = null },
                ) {
                    Text(stringResource(Res.string.common_cancel))
                }
                Button(
                    enabled = !deleting,
                    onClick = {
                        if (deleting) return@Button
                        deleting = true
                        scope.launch {
                            val removed = store.deleteBoost(pending)
                            if (removed) {
                                onChanged()
                                val remaining = shownBoosts.filterNot { it.id == pending.id }
                                shownBoosts = remaining
                                if (remaining.isEmpty()) {
                                    onDialogChange(null)
                                } else {
                                    onDialogChange(dialog.copy(boosts = remaining))
                                }
                                pendingDelete = null
                            } else {
                                deleting = false
                                platform.showMessage(store.reason ?: unboostFailedMessage)
                            }
                        }
                    },
                ) {
                    Text(stringResource(Res.string.delete))
                }
            },
        ) {
            Text(
                text = stringResource(Res.string.posts_boost_delete_confirm_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    val viewLabel = stringResource(Res.string.posts_boost_view)
    val removeLabel = stringResource(Res.string.posts_boost_remove)
    val replyLabel = stringResource(Res.string.posts_reply)
    val anonymous = stringResource(Res.string.posts_anon)
    val anonymousShort = stringResource(Res.string.posts_anon_short)

    CantaDialog(
        onDismissRequest = { onDialogChange(null) },
        title = stringResource(Res.string.posts_boost_title),
        widthFraction = WIDE_DIALOG_WIDTH,
        scrollable = true,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            shownBoosts.forEach { boost ->
                val displayAuthor = boost.author.ifBlank { anonymous }
                val avatarSeed = boost.authorId.ifBlank { boost.author }.ifBlank { anonymousShort }
                val profileOpener = onOpenProfile
                val openProfile: (() -> Unit)? = if (
                    boost.authorId.isNotBlank() && profileOpener != null
                ) {
                    { profileOpener(boost.authorId) }
                } else {
                    null
                }
                val canReply =
                    !thread.post.locked &&
                        authorId.isNotBlank() &&
                        boost.authorId.isNotBlank() &&
                        boost.authorId != authorId &&
                        boost.author.isNotBlank() &&
                        (dialog.commentId == null || targetComment != null)
                val canRemove =
                    authorId.isNotBlank() &&
                        boost.authorId.isNotBlank() &&
                        boost.authorId == authorId

                Column(
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PostAvatar(
                            name = displayAuthor,
                            seed = avatarSeed,
                            size = 36.dp,
                            modifier = Modifier
                                .clip(CircleShape)
                                .then(
                                    if (openProfile != null) {
                                        Modifier.clickable(
                                            role = Role.Button,
                                            onClick = openProfile,
                                        )
                                    } else {
                                        Modifier
                                    },
                                ),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(modifier = Modifier.weight(1f)) {
                            AuthorLabel(
                                name = displayAuthor,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                placeholderForDefault = false,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .then(
                                        if (openProfile != null) {
                                            Modifier.clickable(
                                                role = Role.Button,
                                                onClickLabel = displayAuthor,
                                                onClick = openProfile,
                                            )
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .padding(horizontal = 4.dp, vertical = 6.dp),
                            )
                        }
                        if (canReply) {
                            PostBoostItemAction(
                                label = replyLabel,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                icon = Icons.AutoMirrored.Rounded.Reply,
                                onClick = {
                                    val quote = boostQuoteText(boost.author, boost.body)
                                    if (replyEditor.appendToDraft(targetComment, quote)) {
                                        onDialogChange(null)
                                    } else {
                                        platform.showMessage(tooLongMessage)
                                    }
                                },
                            )
                        }
                        if (canRemove) {
                            PostBoostItemAction(
                                label = removeLabel,
                                tint = MaterialTheme.colorScheme.error,
                                icon = Icons.Rounded.Delete,
                                onClick = {
                                    deleting = false
                                    pendingDelete = boost
                                },
                            )
                        }
                    }
                    if (boost.body.isNotBlank()) {
                        Text(
                            text = boost.body,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(start = 44.dp, top = 2.dp),
                        )
                    }
                }
            }
        }
    }
}

internal fun boostQuoteText(author: String, body: String): String {
    val safeAuthor = author.trim().replace(BoostSpaces, " ")
    val safeBody = body.trim()
    return if (safeBody.isEmpty()) {
        "@$safeAuthor "
    } else {
        buildString {
            safeBody.lineSequence().forEachIndexed { index, line ->
                append("> ")
                if (index == 0) {
                    append(safeAuthor)
                    append('：')
                }
                append(line)
                append('\n')
            }
            append('\n')
            append('@')
            append(safeAuthor)
            append(' ')
        }
    }
}

private val BoostSpaces = Regex("""\s+""")

private data class BoostGroup(
    val text: String,
    val boosts: List<PostBoost>,
)

private fun groupPostBoosts(boosts: List<PostBoost>): List<BoostGroup> {
    val grouped = LinkedHashMap<String, MutableList<PostBoost>>()
    boosts.forEach { boost ->
        val key = boost.body.trim().replace(BoostSpaces, " ")
        if (key.isNotEmpty()) grouped.getOrPut(key) { mutableListOf() }.add(boost)
    }
    return grouped.map { (text, items) -> BoostGroup(text = text, boosts = items) }
}

private data class BoostAvatar(
    val name: String,
    val seed: String,
)

private fun buildBoostAvatars(
    boosts: List<PostBoost>,
    anonymous: String,
    anonymousShort: String,
): List<BoostAvatar> {
    val seen = mutableSetOf<String>()
    val result = mutableListOf<BoostAvatar>()
    boosts.forEach { boost ->
        val identity = boost.authorId.ifBlank { boost.author }.ifBlank { anonymousShort }
        if (seen.add(identity)) {
            result += BoostAvatar(
                name = boost.author.ifBlank { anonymous },
                seed = identity,
            )
        }
    }
    return result.take(3)
}

@Composable
internal fun PostBoostBubbles(
    boosts: List<PostBoost>,
    canAdd: Boolean,
    onView: (List<PostBoost>) -> Unit,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val groups = remember(boosts) { groupPostBoosts(boosts) }
    if (groups.isEmpty() && !canAdd) return
    var expanded by remember(boosts) { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    val addLabel = stringResource(Res.string.posts_boost_add)
    val expandLabel = stringResource(Res.string.posts_boost_expand)
    val collapseLabel = stringResource(Res.string.posts_boost_collapse)
    val viewLabel = stringResource(Res.string.posts_boost_view)

    SubcomposeLayout(modifier = modifier.fillMaxWidth()) { constraints ->
        val availableWidth = if (constraints.hasBoundedWidth) {
            constraints.maxWidth
        } else {
            100_000
        }
        val gap = 6.dp.roundToPx()
        val childConstraints = Constraints(
            minWidth = 0,
            maxWidth = availableWidth,
            minHeight = 0,
        )
        val groupUnits = groups.mapIndexed { index, group ->
            val placeable = subcompose("boost-group-$index") {
                PostBoostChip(
                    group = group,
                    viewLabel = viewLabel,
                    anonymous = stringResource(Res.string.posts_anon),
                    anonymousShort = stringResource(Res.string.posts_anon_short),
                    onClick = { onView(group.boosts) },
                )
            }.single().measure(childConstraints)
            BoostUnit(placeable)
        }
        val addUnit = if (canAdd) {
            val placeable = subcompose("boost-add") {
                PostBoostAddButton(
                    label = addLabel,
                    onClick = onAdd,
                )
            }.single().measure(Constraints(maxWidth = availableWidth))
            BoostUnit(placeable)
        } else {
            null
        }

        val allUnits = buildList {
            addAll(groupUnits)
            addUnit?.let(::add)
        }
        val allFlow = flowBoostUnits(allUnits, availableWidth, gap)
        val overflow = allFlow.lineCount > 2

        val toggleUnit = if (overflow) {
            val label = if (expanded) collapseLabel else expandLabel
            val placeable = subcompose("boost-toggle-$expanded") {
                PostBoostToggleButton(
                    expanded = expanded,
                    label = label,
                    onClick = { expanded = !expanded },
                )
            }.single().measure(Constraints(maxWidth = availableWidth))
            BoostUnit(placeable)
        } else {
            null
        }

        val selectedUnits: List<BoostUnit>
        val selectedFlow: BoostFlow
        if (!overflow || expanded) {
            selectedUnits = buildList {
                addAll(groupUnits)
                toggleUnit?.let(::add)
                addUnit?.let(::add)
            }
            selectedFlow = flowBoostUnits(selectedUnits, availableWidth, gap)
        } else {
            val tail = buildList {
                toggleUnit?.let(::add)
                addUnit?.let(::add)
            }
            var bestUnits = tail
            var bestFlow = flowBoostUnits(bestUnits, availableWidth, gap)
            for (count in groupUnits.size downTo 0) {
                val candidate = buildList {
                    addAll(groupUnits.take(count))
                    addAll(tail)
                }
                val candidateFlow = flowBoostUnits(candidate, availableWidth, gap)
                bestUnits = candidate
                bestFlow = candidateFlow
                if (candidateFlow.lineCount <= 2) break
            }
            selectedUnits = bestUnits
            selectedFlow = bestFlow
        }

        val layoutWidth = constraints.constrainWidth(availableWidth)
        val layoutHeight = constraints.constrainHeight(selectedFlow.height)
        layout(layoutWidth, layoutHeight) {
            selectedUnits.forEachIndexed { index, unit ->
                val offset = selectedFlow.offsets[index]
                unit.placeable.placeRelative(offset.x, offset.y)
            }
        }
    }
}

private data class BoostUnit(
    val placeable: Placeable,
)

private data class BoostFlow(
    val offsets: List<IntOffset>,
    val lineCount: Int,
    val height: Int,
)

private fun flowBoostUnits(
    units: List<BoostUnit>,
    maxWidth: Int,
    gap: Int,
): BoostFlow {
    if (units.isEmpty()) return BoostFlow(emptyList(), lineCount = 0, height = 0)
    val offsets = ArrayList<IntOffset>(units.size)
    var x = 0
    var y = 0
    var rowHeight = 0
    var rowItems = 0
    var lineCount = 1
    units.forEach { unit ->
        val nextX = if (rowItems == 0) 0 else x + gap
        if (rowItems > 0 && nextX + unit.placeable.width > maxWidth) {
            x = 0
            y += rowHeight + gap
            rowHeight = 0
            rowItems = 0
            lineCount++
        }
        val placeX = if (rowItems == 0) 0 else x + gap
        offsets += IntOffset(placeX, y)
        x = placeX + unit.placeable.width
        rowHeight = maxOf(rowHeight, unit.placeable.height)
        rowItems++
    }
    return BoostFlow(
        offsets = offsets,
        lineCount = lineCount,
        height = y + rowHeight,
    )
}

@Composable
private fun PostBoostChip(
    group: BoostGroup,
    viewLabel: String,
    anonymous: String,
    anonymousShort: String,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val grouped = group.boosts.size > 1
    val avatars = remember(group.boosts, anonymous, anonymousShort) {
        buildBoostAvatars(group.boosts, anonymous, anonymousShort)
    }
    val groupDescription = if (grouped) {
        stringResource(Res.string.posts_boost_group, group.text, group.boosts.size)
    } else {
        null
    }
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(scheme.surfaceContainerHighest.copy(alpha = 0.4f))
            .then(
                if (groupDescription != null) {
                    Modifier.semantics { contentDescription = groupDescription }
                } else {
                    Modifier
                },
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClickLabel = viewLabel,
                onClick = onClick,
            )
            .padding(start = 3.dp, top = 3.dp, bottom = 3.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (grouped) {
            PostBoostAvatarStack(avatars)
        } else {
            val avatar = avatars.firstOrNull()
                ?: BoostAvatar(name = anonymous, seed = anonymousShort)
            PostAvatar(
                name = avatar.name,
                seed = avatar.seed,
                size = 20.dp,
            )
        }
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = group.text,
            style = MaterialTheme.typography.bodySmall.copy(lineHeight = 14.sp),
            color = scheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = if (grouped) 180.dp else 220.dp),
        )
        if (grouped) {
            Spacer(modifier = Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(scheme.primary)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(
                    text = group.boosts.size.toString(),
                    fontSize = 10.sp,
                    lineHeight = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onPrimary,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun PostBoostAvatarStack(avatars: List<BoostAvatar>) {
    if (avatars.isEmpty()) return
    val step = 12.dp
    Box(
        modifier = Modifier
            .width(20.dp + step * (avatars.size - 1))
            .height(20.dp),
    ) {
        avatars.forEachIndexed { index, avatar ->
            Box(modifier = Modifier.offset(x = step * index)) {
                PostAvatar(
                    name = avatar.name,
                    seed = avatar.seed,
                    size = 20.dp,
                )
            }
        }
    }
}

@Composable
private fun PostBoostToggleButton(
    expanded: Boolean,
    label: String,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(28.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(scheme.surfaceContainerHighest.copy(alpha = 0.4f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClickLabel = label,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = if (expanded) {
                Icons.Rounded.KeyboardArrowLeft
            } else {
                Icons.Rounded.KeyboardArrowRight
            },
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = scheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PostBoostAddButton(
    label: String,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(28.dp)
            .clip(CircleShape)
            .background(scheme.surfaceContainerHighest.copy(alpha = 0.3f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClickLabel = label,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.Rocket,
            contentDescription = null,
            modifier = Modifier.size(14.dp),
            tint = scheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PostFloorCircleButton(
    label: String,
    tint: Color,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(scheme.surfaceContainerHighest.copy(alpha = 0.3f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClickLabel = label,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.material3.LocalContentColor provides tint,
        ) {
            content()
        }
    }
}

@Composable
private fun PostBoostItemAction(
    label: String,
    tint: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClickLabel = label,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = tint,
        )
    }
}
