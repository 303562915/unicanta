package io.github.samolego.canta.ui.screen

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.chat_send
import io.github.samolego.canta.generated.resources.chat_sending
import io.github.samolego.canta.generated.resources.ct_emoji
import io.github.samolego.canta.generated.resources.ct_expand
import io.github.samolego.canta.generated.resources.ct_hide_emoji
import io.github.samolego.canta.generated.resources.ct_cancel_reply
import io.github.samolego.canta.generated.resources.ct_collapse
import io.github.samolego.canta.generated.resources.posts_reply_hint
import io.github.samolego.canta.ui.component.Emotion
import io.github.samolego.canta.ui.component.EmotionPicker
import io.github.samolego.canta.ui.component.emotionOf
import io.github.samolego.canta.ui.component.rememberEmotionPick
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private val PostQuickReplyFieldShape = RoundedCornerShape(16.dp)
private const val PostQuickReplyRecentLimit = 8
private const val PostQuickReplyOpenDurationMillis = 340
private const val PostQuickReplyCloseDurationMillis = 260
private const val PostQuickReplyKeyboardReturnTimeoutMillis = 900L
internal const val PostQuickReplyInputTag = "post-quick-reply-input"
private val PostQuickReplyFirstHalfEasing = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
private val PostQuickReplySecondHalfEasing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
private val PostQuickReplyContentEasing = CubicBezierEasing(0f, 0f, 0.58f, 1f)
private val postQuickReplyRecent = mutableStateListOf<Emotion>()

private fun postQuickReplyGeometryProgress(progress: Float): Float {
    val midpoint = 1f / 6f
    return if (progress < midpoint) {
        PostQuickReplyFirstHalfEasing.transform(progress / midpoint) * 0.4f
    } else {
        0.4f + PostQuickReplySecondHalfEasing.transform((progress - midpoint) / (1f - midpoint)) * 0.6f
    }
}

@Composable
@OptIn(ExperimentalComposeUiApi::class)
internal fun PostQuickReply(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    sending: Boolean,
    onSend: () -> Unit,
    onExpand: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    replyContextLabel: String = "",
    onClearReplyTarget: () -> Unit = {},
    expanded: Boolean = false,
    interactionEnabled: Boolean = true,
    focusOnOpen: Boolean = false,
    morphProgress: Float = 1f,
    contentOpacity: Float = 1f,
    morphStartRect: Rect? = null,
    floatingPanel: Boolean = false,
    keyboardInsets: WindowInsets = WindowInsets.ime,
) {
    val colors = MaterialTheme.colorScheme
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val density = LocalDensity.current
    val navigationInsets = WindowInsets.navigationBars
    var emojiOpen by remember { mutableStateOf(false) }
    var returningToKeyboard by remember { mutableStateOf(false) }
    var replacedKeyboardHeight by remember { mutableStateOf(0.dp) }
    val emojiInput = emojiOpen && !returningToKeyboard
    val recent = postQuickReplyRecent

    fun keyboardHeightAboveNavigation() = with(density) {
        (keyboardInsets.getBottom(this) - navigationInsets.getBottom(this)).coerceAtLeast(0).toDp()
    }

    fun switchToKeyboard() {
        if (!emojiInput) return
        returningToKeyboard = true
    }

    LaunchedEffect(interactionEnabled, focusOnOpen) {
        if (!interactionEnabled) {
            emojiOpen = false
            returningToKeyboard = false
            keyboard?.hide()
        } else if (focusOnOpen && !emojiOpen) {
            focusRequester.requestFocus()
            keyboard?.show()
        }
    }
    BackHandler(enabled = interactionEnabled) {
        if (emojiInput) {
            switchToKeyboard()
        } else {
            onDismiss()
        }
    }

    val submit: () -> Unit = {
        if (interactionEnabled && !sending && value.text.isNotBlank()) {
            onSend()
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .then(
                if (emojiOpen && interactionEnabled) Modifier else Modifier
                    .windowInsetsPadding(keyboardInsets)
                    .animateContentSize(animationSpec = tween(240, easing = PostQuickReplyContentEasing)),
            )
            .fillMaxWidth()
            .then(if (expanded) Modifier.fillMaxHeight() else Modifier.wrapContentHeight()),
    ) {
        val boundedHeight = if (maxHeight.value.isFinite() && maxHeight > 0.dp) maxHeight else 800.dp
        val emojiPanelHeight = if (replacedKeyboardHeight > 0.dp) {
            replacedKeyboardHeight.coerceAtMost(boundedHeight * 0.55f)
        } else {
            (boundedHeight * 0.42f).coerceAtMost(300.dp)
        }
        LaunchedEffect(returningToKeyboard, interactionEnabled, emojiPanelHeight, keyboardInsets, navigationInsets, density) {
            if (returningToKeyboard && interactionEnabled) {
                withFrameNanos { }
                focusRequester.requestFocus()
                keyboard?.show()
                withTimeoutOrNull(PostQuickReplyKeyboardReturnTimeoutMillis) {
                    snapshotFlow { keyboardHeightAboveNavigation() }.first { height ->
                        height > 0.dp && height >= emojiPanelHeight - 1.dp
                    }
                }
                emojiOpen = false
                returningToKeyboard = false
            }
        }
        val panelColor = lerp(colors.surfaceContainerHighest, colors.surfaceContainerLow, morphProgress)
        val topCornerTarget = with(density) { 24.dp.toPx() }
        val bottomCornerTarget = if (floatingPanel) topCornerTarget else 0f
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (expanded) Modifier.fillMaxHeight() else Modifier.wrapContentHeight())
                .drawWithContent {
                    val panelRect = Rect(Offset.Zero, size)
                    val start = morphStartRect ?: Rect(0f, size.height, size.width, size.height)
                    val clipRect = Rect(
                        left = start.left + (panelRect.left - start.left) * morphProgress,
                        top = start.top + (panelRect.top - start.top) * morphProgress,
                        right = start.right + (panelRect.right - start.right) * morphProgress,
                        bottom = start.bottom + (panelRect.bottom - start.bottom) * morphProgress,
                    )
                    val fromCorner = (morphStartRect?.height ?: 0f) / 2f
                    val topCorner = fromCorner + (topCornerTarget - fromCorner) * morphProgress
                    val bottomCorner = fromCorner + (bottomCornerTarget - fromCorner) * morphProgress
                    val morphShape = Path().apply {
                        addRoundRect(
                            RoundRect(
                                left = clipRect.left,
                                top = clipRect.top,
                                right = clipRect.right,
                                bottom = clipRect.bottom,
                                topLeftCornerRadius = CornerRadius(topCorner, topCorner),
                                topRightCornerRadius = CornerRadius(topCorner, topCorner),
                                bottomRightCornerRadius = CornerRadius(bottomCorner, bottomCorner),
                                bottomLeftCornerRadius = CornerRadius(bottomCorner, bottomCorner),
                            ),
                        )
                    }
                    clipPath(morphShape) { this@drawWithContent.drawContent() }
                },
            shape = RectangleShape,
            color = panelColor,
            tonalElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = 16.dp,
                        top = if (replyContextLabel.isBlank()) 16.dp else 8.dp,
                        end = 12.dp,
                        bottom = 8.dp,
                    )
                    .then(if (floatingPanel) Modifier else Modifier.navigationBarsPadding())
                    .alpha(contentOpacity),
            ) {
            if (replyContextLabel.isNotBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 2.dp, end = 2.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Reply,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = colors.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = replyContextLabel,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    IconButton(
                        onClick = onClearReplyTarget,
                        enabled = interactionEnabled && !sending,
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                             imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(Res.string.ct_cancel_reply),
                            modifier = Modifier.size(16.dp),
                            tint = colors.onSurfaceVariant,
                        )
                    }
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = expanded)
                    .clip(PostQuickReplyFieldShape)
                    .background(colors.surfaceContainerHighest)
                    .then(
                        if (emojiInput && interactionEnabled && !sending) {
                            Modifier.pointerInput(Unit) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(
                                        requireUnconsumed = false,
                                        pass = PointerEventPass.Initial,
                                    )
                                    val up = waitForUpOrCancellation(pass = PointerEventPass.Initial)
                                    if (up != null && up.id == down.id &&
                                        up.uptimeMillis - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis &&
                                        (up.position - down.position).getDistance() <= viewConfiguration.touchSlop
                                    ) {
                                        switchToKeyboard()
                                    }
                                }
                            }
                        } else Modifier,
                    )
                    .padding(horizontal = 14.dp, vertical = 14.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .then(
                            if (expanded) Modifier.fillMaxHeight()
                            else Modifier.heightIn(min = 72.dp, max = 192.dp)
                        ),
                ) {
                    BasicTextField(
                        value = value,
                        onValueChange = onValueChange,
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (expanded) Modifier.fillMaxHeight()
                                else Modifier.heightIn(min = 72.dp, max = 192.dp)
                            )
                            .focusRequester(focusRequester)
                            .testTag(PostQuickReplyInputTag),
                        enabled = interactionEnabled,
                        readOnly = !interactionEnabled || emojiInput || sending,
                        minLines = 3,
                        maxLines = if (expanded) Int.MAX_VALUE else 8,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
                        textStyle = MaterialTheme.typography.bodyLarge.merge(
                            TextStyle(color = colors.onSurface),
                        ),
                        cursorBrush = SolidColor(colors.primary),
                        decorationBox = { innerTextField ->
                            Box {
                                if (value.text.isEmpty()) {
                                    Text(
                                        text = stringResource(Res.string.posts_reply_hint),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = colors.onSurfaceVariant,
                                    )
                                }
                                innerTextField()
                            }
                        },
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    enabled = interactionEnabled && !sending,
                    onClick = {
                        if (emojiInput) {
                            switchToKeyboard()
                        } else if (returningToKeyboard) {
                            returningToKeyboard = false
                            keyboard?.hide()
                        } else {
                            replacedKeyboardHeight = keyboardHeightAboveNavigation()
                            emojiOpen = true
                            keyboard?.hide()
                            focusRequester.requestFocus()
                        }
                    },
                ) {
                    Icon(
                        imageVector = if (emojiInput) Icons.Rounded.Keyboard else Icons.Rounded.EmojiEmotions,
                        contentDescription = stringResource(
                            if (emojiInput) Res.string.ct_hide_emoji else Res.string.ct_emoji,
                        ),
                    )
                }
                IconButton(
                    onClick = onExpand,
                    enabled = interactionEnabled && !sending,
                ) {
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.KeyboardArrowDown else Icons.Rounded.OpenInFull,
                        contentDescription = stringResource(
                            if (expanded) Res.string.ct_collapse else Res.string.ct_expand,
                        ),
                        tint = colors.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.weight(1f))
                val sendLabel = stringResource(if (sending) Res.string.chat_sending else Res.string.chat_send)
                Button(
                    onClick = submit,
                    enabled = interactionEnabled && value.text.isNotBlank() && !sending,
                    shape = RoundedCornerShape(percent = 50),
                    modifier = Modifier.height(38.dp).widthIn(min = 72.dp)
                        .then(if (sending) Modifier.semantics { contentDescription = sendLabel } else Modifier),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 18.dp),
                ) {
                    if (sending) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Text(sendLabel, fontWeight = FontWeight.Medium)
                    }
                }
            }
            if (recent.isNotEmpty() && !emojiOpen && !sending) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    recent.forEach { emotion ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(enabled = interactionEnabled) {
                                    insertEmotion(value, emotion, onValueChange, recent)
                                }
                                .padding(6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Image(
                                painter = painterResource(emotion.resource),
                                contentDescription = emotion.name,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                    }
                    repeat((PostQuickReplyRecentLimit - recent.size).coerceAtLeast(0)) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
            if (emojiOpen && interactionEnabled) {
                EmotionPicker(
                    onPick = { emotion -> if (emojiInput && !sending) insertEmotion(value, emotion, onValueChange, recent) },
                    onDelete = { if (emojiInput && !sending) onValueChange(value.deleteBackward()) },
                    onKeyboard = ::switchToKeyboard,
                    onSend = submit,
                    canSend = emojiInput && value.text.isNotBlank() && !sending,
                    panelHeight = emojiPanelHeight,
                )
            }
        }
        }
    }
}

@Composable
internal fun PostQuickReplyOverlay(
    open: Boolean,
    anchor: Rect?,
    value: TextFieldValue,
    sending: Boolean,
    onValueChange: (TextFieldValue) -> Unit,
    onSend: () -> Unit,
    replyContextLabel: String?,
    onClearReplyTarget: (() -> Unit)?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val expansion = remember { Animatable(0f) }
    var panelOrigin by remember { mutableStateOf<Offset?>(null) }
    var sourceAnchor by remember { mutableStateOf<Rect?>(null) }
    var expanded by remember { mutableStateOf(false) }

    LaunchedEffect(open) {
        if (open) {
            sourceAnchor = anchor?.takeIf { it.width > 0f && it.height > 0f }
        }
        expansion.animateTo(
            targetValue = if (open) 1f else 0f,
            animationSpec = tween(
                durationMillis = if (open) {
                    PostQuickReplyOpenDurationMillis
                } else {
                    PostQuickReplyCloseDurationMillis
                },
                easing = LinearEasing,
            ),
        )
        if (!open) {
            expanded = false
            panelOrigin = null
            sourceAnchor = null
        }
    }

    val progress = expansion.value.coerceIn(0f, 1f)
    val morphProgress = postQuickReplyGeometryProgress(progress)
    val contentOpacity = PostQuickReplyContentEasing.transform(
        ((progress - 0.35f) / 0.65f).coerceIn(0f, 1f),
    )
    if (open || progress > 0.001f) {
        BoxWithConstraints(
            modifier = modifier.fillMaxSize(),
        ) {
            val floatingPanel = maxWidth > 600.dp
            val panelWidth = if (floatingPanel) {
                (maxWidth - 32.dp).coerceAtMost(840.dp)
            } else {
                maxWidth
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(progress * 0.32f)
                    .background(Color.Black)
                    .clickable(
                        enabled = open || progress > 0.001f,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    ),
            )

            Box(
                modifier = Modifier
                    .matchParentSize()
                    .then(
                        if (floatingPanel) {
                            Modifier.navigationBarsPadding().padding(vertical = 16.dp)
                        } else {
                            Modifier
                        },
                    ),
            ) {
                PostQuickReply(
                    value = value,
                    onValueChange = onValueChange,
                    sending = sending,
                    onSend = onSend,
                    onExpand = { expanded = !expanded },
                    onDismiss = onDismiss,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .width(panelWidth)
                        .onGloballyPositioned { panelOrigin = it.positionInRoot() },
                    replyContextLabel = replyContextLabel.orEmpty(),
                    onClearReplyTarget = onClearReplyTarget ?: {},
                    expanded = expanded,
                    interactionEnabled = open,
                    focusOnOpen = progress == 1f,
                    morphProgress = morphProgress,
                    contentOpacity = contentOpacity,
                    morphStartRect = panelOrigin?.let { origin -> sourceAnchor?.translate(-origin) },
                    floatingPanel = floatingPanel,
                )
            }
        }
    }
}

private fun insertEmotion(
    value: TextFieldValue,
    emotion: Emotion,
    onValueChange: (TextFieldValue) -> Unit,
    recent: MutableList<Emotion>,
) {
    val start = value.selection.min.coerceIn(0, value.text.length)
    val end = value.selection.max.coerceIn(start, value.text.length)
    val token = emotion.token
    val text = value.text.replaceRange(start, end, token)
    val cursor = start + token.length
    onValueChange(value.copy(text = text, selection = TextRange(cursor), composition = null))
    rememberEmotionPick(emotion.name)
    recent.remove(emotion)
    recent.add(0, emotion)
    while (recent.size > PostQuickReplyRecentLimit) recent.removeAt(recent.lastIndex)
}

private fun TextFieldValue.deleteBackward(): TextFieldValue {
    val start = selection.min.coerceIn(0, text.length)
    val end = selection.max.coerceIn(start, text.length)
    if (start != end) {
        return copy(
            text = text.removeRange(start, end),
            selection = TextRange(start),
            composition = null,
        )
    }
    if (start == 0) return this

    val tokenStart = text.lastIndexOf('[', start - 1)
    val tokenEnd = start - 1
    val deleteStart = if (tokenStart >= 0 && text[tokenEnd] == ']' &&
        emotionOf(text.substring(tokenStart + 1, tokenEnd)) != null
    ) {
        tokenStart
    } else if (start >= 2 && text[start - 1].isLowSurrogate() && text[start - 2].isHighSurrogate()) {
        start - 2
    } else {
        start - 1
    }
    return copy(
        text = text.removeRange(deleteStart, start),
        selection = TextRange(deleteStart),
        composition = null,
    )
}
