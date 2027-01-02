package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.chat_switch_keyboard
import io.github.samolego.canta.generated.resources.ct_emoji
import io.github.samolego.canta.generated.resources.posts_boost_input_reply
import io.github.samolego.canta.generated.resources.posts_boost_placeholder
import io.github.samolego.canta.generated.resources.posts_boost_send
import io.github.samolego.canta.generated.resources.posts_boost_sending
import io.github.samolego.canta.generated.resources.posts_close
import io.github.samolego.canta.ui.component.EmotionFieldDisplay
import io.github.samolego.canta.ui.component.EmotionFieldTransformation
import io.github.samolego.canta.ui.component.EmotionPicker
import io.github.samolego.canta.ui.component.emotionFieldDisplayOf
import io.github.samolego.canta.ui.component.emotionOf
import io.github.samolego.canta.ui.component.rememberEmotionPick
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private const val BoostVisibleLimit = 16
private const val BoostBodyLimit = 40

internal data class BoostInputLength(val visible: Int, val raw: Int) {
    val asReply: Boolean get() = visible > BoostVisibleLimit || raw > BoostBodyLimit
}

// Fluxdo counts each inline sticker once. Edge counts the code points in its stored [name] too.
internal fun boostInputLength(display: EmotionFieldDisplay): BoostInputLength {
    fun codePoints(value: String) = value.indices.count { index ->
        index == 0 || !value[index].isLowSurrogate() || !value[index - 1].isHighSurrogate()
    }
    return BoostInputLength(codePoints(display.shown.text), codePoints(display.body.trim()))
}

// IMEs and physical keyboards can address offsets inside a token hidden by the transformation.
private fun String.boostBoundary(offset: Int, preferEnd: Boolean): Int {
    val at = offset.coerceIn(0, length)
    if (at <= 0 || at >= length) return at
    if (this[at].isLowSurrogate() && this[at - 1].isHighSurrogate()) {
        return if (preferEnd) at + 1 else at - 1
    }
    val open = lastIndexOf('[', at - 1)
    if (open < 0) return at
    val close = indexOf(']', open + 1)
    if (close < at || emotionOf(substring(open + 1, close)) == null) return at
    return if (preferEnd) close + 1 else open
}

internal fun TextFieldValue.replaceBoostSelection(replacement: String): TextFieldValue {
    val start = text.boostBoundary(selection.min, preferEnd = selection.collapsed)
    val end = text.boostBoundary(selection.max, preferEnd = true)
    return TextFieldValue(text.replaceRange(start, end, replacement), TextRange(start + replacement.length))
}

internal fun TextFieldValue.boostBackspace(): TextFieldValue {
    if (!selection.collapsed) return replaceBoostSelection("")
    if (selection.end == 0) return this
    return copy(selection = TextRange(selection.end - 1, selection.end)).replaceBoostSelection("")
}

private fun TextFieldValue.snapBoostSelection(): TextFieldValue {
    if (selection.collapsed) {
        val caret = text.boostBoundary(selection.end, preferEnd = true)
        return if (caret == selection.end) this else copy(selection = TextRange(caret))
    }
    val lower = text.boostBoundary(selection.min, preferEnd = false)
    val upper = text.boostBoundary(selection.max, preferEnd = true)
    val snapped = if (selection.start <= selection.end) {
        TextRange(lower, upper)
    } else {
        TextRange(upper, lower)
    }
    return if (snapped == selection) this else copy(selection = snapped)
}

private data class BoostTokenSpan(val start: Int, val end: Int)

private data class BoostTextChange(
    val previousStart: Int,
    val previousEnd: Int,
    val nextStart: Int,
    val nextEnd: Int,
) {
    fun affects(token: BoostTokenSpan): Boolean =
        affects(previousStart, previousEnd, token)
}

private fun affects(start: Int, end: Int, token: BoostTokenSpan): Boolean =
    if (start == end) {
        start > token.start && start < token.end
    } else {
        start < token.end && end > token.start
    }

private fun String.boostTokenSpans(): List<BoostTokenSpan> {
    val spans = mutableListOf<BoostTokenSpan>()
    var open = indexOf('[', 0)
    while (open >= 0) {
        val close = indexOf(']', open + 1)
        if (close < 0) break
        if (emotionOf(substring(open + 1, close)) != null) {
            spans += BoostTokenSpan(open, close + 1)
            open = indexOf('[', close + 1)
        } else {
            open = indexOf('[', open + 1)
        }
    }
    return spans
}

private fun boostTextChange(previous: String, next: String): BoostTextChange? {
    if (previous == next) return null
    val sharedLimit = minOf(previous.length, next.length)
    var prefix = 0
    while (prefix < sharedLimit && previous[prefix] == next[prefix]) prefix++
    var suffix = 0
    val suffixLimit = sharedLimit - prefix
    while (
        suffix < suffixLimit &&
        previous[previous.lastIndex - suffix] == next[next.lastIndex - suffix]
    ) {
        suffix++
    }
    return BoostTextChange(
        previousStart = prefix,
        previousEnd = previous.length - suffix,
        nextStart = prefix,
        nextEnd = next.length - suffix,
    )
}

private fun mapBoostOffset(
    offset: Int,
    removeStart: Int,
    removeEnd: Int,
    change: BoostTextChange,
): Int {
    val insertionEnd = removeStart + (change.nextEnd - change.nextStart)
    val discardedSuffix = removeEnd - change.previousEnd
    val keptSuffixStart = change.nextEnd + discardedSuffix
    return when {
        offset <= removeStart -> offset
        offset <= change.nextStart -> removeStart
        offset <= change.nextEnd -> removeStart + (offset - change.nextStart)
        offset <= keptSuffixStart -> insertionEnd
        else -> insertionEnd + (offset - keptSuffixStart)
    }
}

private fun repairBoostTokens(previous: String, next: TextFieldValue): TextFieldValue? {
    val change = boostTextChange(previous, next.text) ?: return null
    val previousTokens = previous.boostTokenSpans()
    val affected = previousTokens.filter(change::affects)
    if (affected.isEmpty()) return null

    // A valid token that overlaps the edit is the new source of truth. Keep the following text
    // intact even when it resembles the tail of the old token.
    if (next.text.boostTokenSpans().any { affects(change.nextStart, change.nextEnd, it) }) {
        return null
    }

    val removeStart = minOf(change.previousStart, affected.minOf { it.start })
    val removeEnd = maxOf(change.previousEnd, affected.maxOf { it.end })
    val replacement = next.text.substring(change.nextStart, change.nextEnd)
    val repaired = previous.substring(0, removeStart) + replacement + previous.substring(removeEnd)
    val start = mapBoostOffset(next.selection.start, removeStart, removeEnd, change)
        .coerceIn(0, repaired.length)
    val end = mapBoostOffset(next.selection.end, removeStart, removeEnd, change)
        .coerceIn(0, repaired.length)
    return TextFieldValue(repaired, TextRange(start, end)).snapBoostSelection()
}

internal data class BoostImeState(
    val value: TextFieldValue = TextFieldValue(),
    val compositionBaseText: String? = null,
) {
    fun edit(next: TextFieldValue): BoostImeState {
        if (next.composition != null) {
            return BoostImeState(next, compositionBaseText ?: value.text)
        }
        val previous = compositionBaseText ?: value.text
        val repaired = repairBoostTokens(previous, next)
        if (repaired != null) return BoostImeState(repaired)
        return BoostImeState(next.snapBoostSelection())
    }
}

internal fun TextFieldValue.boostImeEdit(next: TextFieldValue): TextFieldValue =
    BoostImeState(this).edit(next).value

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PostBoostInput(
    busy: Boolean,
    onDismiss: () -> Unit,
    onSend: (String) -> Unit,
    onReply: (String) -> Unit,
) {
    var field by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    var compositionBaseText by rememberSaveable { mutableStateOf<String?>(null) }
    val display = remember(field.text) { emotionFieldDisplayOf(field.text) }
    val length = remember(display) { boostInputLength(display) }
    val canSubmit = !busy && compositionBaseText == null && field.text.isNotBlank()
    val submit = {
        if (canSubmit) {
            val body = field.text.trim()
            if (length.asReply) onReply(body) else onSend(body)
        }
    }
    BasicAlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val colors = MaterialTheme.colorScheme
        val focus = remember { FocusRequester() }
        val keyboard = LocalSoftwareKeyboardController.current
        val touch = LocalInputModeManager.current.inputMode == InputMode.Touch
        val density = LocalDensity.current
        val ime = WindowInsets.ime
        val navigation = WindowInsets.navigationBars
        var showPicker by remember { mutableStateOf(true) }
        var returning by remember { mutableStateOf(false) }
        var pickerHeight by remember { mutableStateOf(280.dp) }
        val picking = showPicker && !returning
        fun keyboardHeight() = with(density) {
            (ime.getBottom(this) - navigation.getBottom(this)).coerceAtLeast(0).toDp()
        }
        fun switchToKeyboard() {
            if (!busy && picking) returning = true
        }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val panelHeight = pickerHeight.coerceAtMost(maxHeight * 0.65f)
            // Keep the panel in place until the IME can take over its height.
            LaunchedEffect(returning) {
                if (!returning) return@LaunchedEffect
                withFrameNanos { }
                focus.requestFocus()
                if (touch && keyboard != null) {
                    keyboard.show()
                    withTimeoutOrNull(900L) {
                        snapshotFlow { keyboardHeight() }.first { it > 0.dp && it >= panelHeight - 1.dp }
                    }
                }
                showPicker = false
                returning = false
            }
            Spacer(Modifier.matchParentSize().clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = !busy,
                onClickLabel = stringResource(Res.string.posts_close),
                onClick = onDismiss,
            ))
            Surface(
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                color = colors.surfaceContainerLow,
            ) {
                Column(
                    modifier = Modifier.navigationBarsPadding().then(if (showPicker) Modifier else Modifier.imePadding()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Spacer(Modifier.padding(top = 8.dp, bottom = 12.dp).size(36.dp, 4.dp)
                        .background(colors.onSurfaceVariant.copy(alpha = 0.3f), RoundedCornerShape(2.dp)))
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            enabled = !busy && !returning,
                            onClick = {
                                if (picking) {
                                    switchToKeyboard()
                                } else {
                                    val height = keyboardHeight()
                                    if (height > 0.dp) pickerHeight = height
                                    showPicker = true
                                    keyboard?.hide()
                                }
                            },
                        ) {
                            Icon(
                                imageVector = if (picking) Icons.Rounded.Keyboard else Icons.Rounded.EmojiEmotions,
                                contentDescription = stringResource(if (picking) Res.string.chat_switch_keyboard else Res.string.ct_emoji),
                            )
                        }
                        BoostField(
                            value = field,
                            display = display,
                            onChange = {
                                val edited = BoostImeState(field, compositionBaseText).edit(it)
                                field = edited.value
                                compositionBaseText = edited.compositionBaseText
                            },
                            length = length,
                            busy = busy,
                            picking = picking && touch,
                            onKeyboard = ::switchToKeyboard,
                            onSubmit = submit,
                            modifier = Modifier.weight(1f),
                            focus = focus,
                        )
                        IconButton(onClick = submit, enabled = canSubmit) {
                            if (busy) {
                                val label = stringResource(Res.string.posts_boost_sending)
                                CircularProgressIndicator(Modifier.size(20.dp).semantics { contentDescription = label }, strokeWidth = 2.dp)
                            } else {
                                Icon(
                                    imageVector = if (length.asReply) Icons.AutoMirrored.Rounded.Reply else Icons.AutoMirrored.Rounded.Send,
                                    contentDescription = stringResource(if (length.asReply) Res.string.posts_boost_input_reply else Res.string.posts_boost_send),
                                    tint = if (canSubmit) colors.primary else colors.onSurfaceVariant.copy(alpha = 0.3f),
                                )
                            }
                        }
                    }
                    if (length.asReply) {
                        Text(
                            text = stringResource(Res.string.posts_boost_input_reply),
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                    }
                    if (showPicker) {
                        EmotionPicker(
                            panelHeight = panelHeight,
                            onPick = { emotion ->
                                if (picking && !busy) {
                                    field = field.replaceBoostSelection(emotion.token)
                                    compositionBaseText = null
                                    rememberEmotionPick(emotion.name)
                                }
                            },
                            onDelete = {
                                if (picking && !busy) {
                                    field = field.boostBackspace()
                                    compositionBaseText = null
                                }
                            },
                            onKeyboard = ::switchToKeyboard,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BoostField(
    value: TextFieldValue,
    display: EmotionFieldDisplay,
    onChange: (TextFieldValue) -> Unit,
    length: BoostInputLength,
    busy: Boolean,
    picking: Boolean,
    onKeyboard: () -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier,
    focus: FocusRequester,
) {
    val colors = MaterialTheme.colorScheme
    val stickers = display.cells.map { painterResource(it.emotion.resource) }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val scroll = rememberScrollState()
    LaunchedEffect(layout, value.selection, scroll.viewportSize) {
        val line = layout ?: return@LaunchedEffect
        if (line.layoutInput.text.text != display.shown.text || scroll.viewportSize == 0) return@LaunchedEffect
        val offset = display.mapping.originalToTransformed(value.selection.end)
        val caret = line.getCursorRect(offset).left.toInt()
        val right = scroll.value + scroll.viewportSize
        if (caret < scroll.value) scroll.scrollTo(caret)
        if (caret >= right) scroll.scrollTo(caret - scroll.viewportSize + 1)
    }
    val interactions = remember { MutableInteractionSource() }
    LaunchedEffect(picking, busy) {
        if (picking && !busy) interactions.interactions.collect { if (it is PressInteraction.Release) onKeyboard() }
    }
    Row(
        modifier = modifier.background(colors.surfaceContainerHighest.copy(alpha = 0.4f), RoundedCornerShape(20.dp))
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) {
            if (value.text.isEmpty()) {
                Text(
                    text = stringResource(Res.string.posts_boost_placeholder),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = colors.onSurfaceVariant.copy(alpha = 0.6f),
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onChange,
                readOnly = picking || busy,
                singleLine = true,
                interactionSource = interactions,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onSubmit() }),
                cursorBrush = SolidColor(colors.primary),
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
                visualTransformation = remember(display) { EmotionFieldTransformation(display) },
                onTextLayout = { layout = it },
                modifier = Modifier.fillMaxWidth().focusRequester(focus)
                    // Scroll the field and its sticker images as one line.
                    .horizontalScroll(scroll)
                    .drawBehind {
                        val line = layout ?: return@drawBehind
                        display.cells.forEachIndexed { index, cell ->
                            if (cell.index >= line.layoutInput.text.length) return@forEachIndexed
                            val bounds = line.getBoundingBox(cell.index)
                            val side = minOf(bounds.width, bounds.height)
                            if (side <= 0f) return@forEachIndexed
                            translate(bounds.center.x - side / 2, bounds.center.y - side / 2) {
                                with(stickers[index]) { draw(size = Size(side, side)) }
                            }
                        }
                    },
            )
        }
        Text(
            text = if (length.raw > BoostBodyLimit && length.visible <= BoostVisibleLimit) {
                "${length.raw}/$BoostBodyLimit"
            } else {
                "${length.visible}/$BoostVisibleLimit"
            },
            modifier = Modifier.padding(start = 6.dp),
            style = MaterialTheme.typography.labelSmall,
            color = if (length.asReply) colors.error else colors.onSurfaceVariant,
            maxLines = 1,
        )
    }
}
