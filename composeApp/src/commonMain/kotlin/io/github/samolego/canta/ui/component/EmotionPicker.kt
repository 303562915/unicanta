package io.github.samolego.canta.ui.component

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.compose.resources.painterResource
import io.github.samolego.canta.generated.resources.ep_all
import io.github.samolego.canta.generated.resources.ep_delete_last
import io.github.samolego.canta.generated.resources.ep_dress_up
import io.github.samolego.canta.generated.resources.ep_tab_all
import io.github.samolego.canta.generated.resources.ep_tab_fx
import io.github.samolego.canta.generated.resources.ep_recent
import io.github.samolego.canta.generated.resources.ep_send
import io.github.samolego.canta.generated.resources.chat_switch_keyboard
import org.jetbrains.compose.resources.stringResource
import io.github.samolego.canta.generated.resources.Res

/**
 * The last few stickers this install picked, newest first.
 *
 * Keys rather than pictures: the pictures live in [EMOTIONS], and what a thumb needs back is the
 * order it left them in. It is kept in the process for now — a sticker history is a convenience,
 * not something worth a storage round trip on every launch — and until something has been picked
 * the picker simply shows its one grid.
 */
private val recentEmotions = mutableStateListOf<String>()

/** How many stickers the 常用 row remembers: one row of eight, filling the panel's width once. */
private const val RECENT_LIMIT = 8

/** Remembers that [key] was picked, moving it to the front of the 常用 row. */
fun rememberEmotionPick(key: String) {
    recentEmotions.remove(key)
    recentEmotions.add(0, key)
    while (recentEmotions.size > RECENT_LIMIT) {
        recentEmotions.removeAt(recentEmotions.lastIndex)
    }
}

/** One run of a comment body: words, or one sticker standing where its key was written. */
sealed interface EmotionSpan {
    data class Words(val text: String) : EmotionSpan
    data class Sticker(
        val emotion: Emotion,
        /** The bracketed text actually present in the body; legacy bodies may carry the file key. */
        val sourceToken: String = emotion.token,
    ) : EmotionSpan
}

private val EmotionSpan.Sticker.sourceTokenOrCanonical: String
    get() = sourceToken.takeIf { it.endsWith(']') } ?: emotion.token

/**
 * Splits a comment body into the words it is and the stickers it carries.
 *
 * A sticker is written as `[weixiao]` in the body, which is what the composer inserts and what the
 * backend stores. Everything between two such tokens is words, including a bracket that names
 * nothing: `[not_a_sticker]` stays on screen as typed rather than vanishing, because a comment that
 * silently loses characters is worse than one showing its own syntax.
 */
fun parseEmotionBody(body: String): List<EmotionSpan> {
    val spans = mutableListOf<EmotionSpan>()
    val words = StringBuilder()
    var index = 0
    while (index < body.length) {
        val open = body.indexOf('[', index)
        if (open < 0) {
            words.append(body, index, body.length)
            break
        }
        val close = body.indexOf(']', open + 1)
        if (close < 0) {
            words.append(body, index, body.length)
            break
        }
        val emotion = emotionOf(body.substring(open + 1, close))
        if (emotion == null) {
            // Not a sticker: keep the opening bracket as text and carry on from just after it, so
            // "[a][b]" and "[]]" both survive intact.
            words.append(body, index, open + 1)
            index = open + 1
            continue
        }
        if (open > index) words.append(body, index, open)
        if (words.isNotEmpty()) {
            spans += EmotionSpan.Words(words.toString())
            words.clear()
        }
        spans += EmotionSpan.Sticker(emotion, body.substring(open, close + 1))
        index = close + 1
    }
    if (words.isNotEmpty()) spans += EmotionSpan.Words(words.toString())
    return spans
}

/** The id one sticker occurrence is drawn under: its span index, not its name — a body may carry the
 * same sticker twice, and two inline contents cannot share an id. */
internal fun EmotionInlineId(index: Int): String = "emotion-$index"

/**
 * The body as text with its stickers replaced by inline pictures: what every place that shows a
 * comment draws, from the thread to the field it is typed into.
 *
 * The tokens are what the string carries — [an annotated string] keeps them as the placeholder's
 * alternative text, and the caller that needs the tokens back (an editor) reads them from there.
 */
@Composable
internal fun rememberEmotionDocument(
    spans: List<EmotionSpan>,
    /**
     * 图片放大到几倍。1f 是正文里的样子（一个字符高）；聊天气泡里「只有表情」的那条传 3f，
     * 一张 28 的画面读得出是哪个表情，和微信/抖音一致。
     */
    scale: Float = 1f,
): EmotionDocument {
    val inline = remember(spans, scale) {
        spans.mapIndexedNotNull { index, span ->
            if (span !is EmotionSpan.Sticker) return@mapIndexedNotNull null
            EmotionInlineId(index) to androidx.compose.foundation.text.InlineTextContent(
                // A placeholder is measured in text units, not dp: it stands where a character of
                // the paragraph would, so the line it is on keeps its height.
                placeholder = Placeholder(
                    width = EmotionInlineSizeSp * scale,
                    height = EmotionInlineSizeSp * scale,
                    placeholderVerticalAlign = PlaceholderVerticalAlign.Center,
                ),
            ) {
                Image(
                    painter = painterResource(span.emotion.resource),
                    contentDescription = stringResource(span.emotion.displayRes),
                    modifier = Modifier.size(EmotionInlineSize * scale),
                )
            }
        }.toMap()
    }
    val annotated = remember(spans) {
        buildAnnotatedString {
            spans.forEachIndexed { index, span ->
                when (span) {
                    is EmotionSpan.Words -> append(span.text)
                    is EmotionSpan.Sticker ->
                        appendInlineContent(EmotionInlineId(index), span.sourceTokenOrCanonical)
                }
            }
        }
    }
    return EmotionDocument(annotated = annotated, inline = inline)
}

/** What [rememberEmotionDocument] hands back: the paragraph, and the pictures it refers to. */
internal data class EmotionDocument(
    val annotated: AnnotatedString,
    val inline: Map<String, androidx.compose.foundation.text.InlineTextContent>,
)

/**
 * 正文里被点到的那一截：`@` 开头，一直到空白或下一个 `@` 为止。
 *
 * 只认形态不认名单：正文里的名字是发的人当时打的那几个字，可能早改过了，也可能根本不是群里
 * 任何一个人（手动打的 `@`）。标色只是让它在一段话里显眼，确认"点到了谁"是后端名单的事。
 */
private val MentionPattern = Regex("@[^\\s@]+")

/** 把 [body] 里的 `@某某` 上成 [color]，其余原样。 */
private fun mentionStyled(
    body: String,
    color: Color,
    onMentionClick: ((String) -> Unit)? = null,
): AnnotatedString = buildAnnotatedString {
    var cursor = 0
    MentionPattern.findAll(body).forEach { hit ->
        append(body.substring(cursor, hit.range.first))
        appendOneMention(hit.value, color, onMentionClick)
        cursor = hit.range.last + 1
    }
    append(body.substring(cursor))
}

/**
 * 写一截 `@某某`：给了 [onMentionClick] 就带可点击的 LinkAnnotation，
 * 点了把名字（去掉 `@`）交回去；没给就只是加粗标色。
 */
private fun AnnotatedString.Builder.appendOneMention(
    token: String,
    color: Color?,
    onMentionClick: ((String) -> Unit)?,
) {
    val style = SpanStyle(color = color ?: Color.Unspecified, fontWeight = FontWeight.SemiBold)
    if (onMentionClick == null) {
        withStyle(style) { append(token) }
        return
    }
    val handle = token.removePrefix("@")
    withLink(
        LinkAnnotation.Clickable(
            tag = "mention:" + handle,
            // 链接的默认样式带下划线：这里显式给一份没有 textDecoration 的样式，
            // @ 只保留颜色和字重，看起来是"名字"而不是一条超链接。
            styles = TextLinkStyles(style = style.copy(textDecoration = null)),
            linkInteractionListener = { onMentionClick(handle) },
        ),
    ) {
        withStyle(style) { append(token) }
    }
}

/**
 * 正文里被点到的那一截 `http(s)://...`：和 [io.github.samolego.canta.ui.component.text.UrlText]
 * 用同一套形态，群里有人贴发布页/下载页时点一下就能跳到浏览器（`LinkAnnotation.Url` 的点击由
 * Compose 交给环境里的 `LocalUriHandler`，和 UrlText 一致）。
 */
private val ChatUrlPattern = Regex("""(https?://[^\s<>"')\]]+)""")

/** 普通段：先原样写进去，再把这一段里的 `@某某` 标色（偏移量按段内位置补齐）。 */
private fun AnnotatedString.Builder.appendMentioned(
    text: String,
    color: Color?,
    onMentionClick: ((String) -> Unit)? = null,
) {
    var cursor = 0
    MentionPattern.findAll(text).forEach { hit ->
        append(text.substring(cursor, hit.range.first))
        appendOneMention(hit.value, color, onMentionClick)
        cursor = hit.range.last + 1
    }
    append(text.substring(cursor))
}

/**
 * 正文的纯文字版：`@某某` 标色 + `http(s)` 链接带下划线且可点。
 *
 * 链接那一截不再参与 `@` 处理——一个地址里的 `@` 是邮箱的一部分，标成提及只会看着像错的。
 */
private val ChatTokenPattern = Regex(
    """(https?://[^\s<>"')\]]+)|(@[^\s@]+)|([a-z][a-z0-9_]*?(?:\.[a-z][a-z0-9_]*){2,})""",
)

private fun chatBodyStyled(
    body: String,
    mentionColor: Color?,
    onOpenUrl: ((String) -> Unit)? = null,
    onMentionClick: ((String) -> Unit)? = null,
    onOpenPackage: ((String) -> Unit)? = null,
): AnnotatedString = buildAnnotatedString {
    var cursor = 0
    ChatTokenPattern.findAll(body).forEach { hit ->
        append(body.substring(cursor, hit.range.first))
        val token = hit.value
        when {
            token.startsWith("http://") || token.startsWith("https://") -> {
                val listener = onOpenUrl?.let { open -> LinkInteractionListener { open(token) } }
                withLink(LinkAnnotation.Url(url = token, linkInteractionListener = listener)) {
                    withStyle(SpanStyle(textDecoration = TextDecoration.Underline)) { append(token) }
                }
            }
            token.startsWith("@") -> appendOneMention(token, mentionColor, onMentionClick)
            else -> {
                // 包名（com.example.app 这种三段以上）：点一下开应用详情，和链接一个手感。
                if (onOpenPackage == null) {
                    append(token)
                } else {
                    withLink(
                        LinkAnnotation.Clickable(
                            tag = "pkg:" + token,
                            styles = TextLinkStyles(
                                style = SpanStyle(
                                    color = mentionColor ?: Color.Unspecified,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                            ),
                            linkInteractionListener = { onOpenPackage(token) },
                        ),
                    ) { append(token) }
                }
            }
        }
        cursor = hit.range.last + 1
    }
    append(body.substring(cursor))
}
/**
 * A comment body with its stickers drawn as pictures.
 *
 * Text and stickers live in one annotated string rather than a row of views: a paragraph wraps, and
 * a row of images beside a line of text would not — the third sticker in a sentence would run off
 * the edge instead of moving to the next line. A body with no sticker in it takes the plain path,
 * so ordinary text keeps whatever line breaking it had before.
 */
@Composable
fun EmotionText(
    body: String,
    fontSize: Int = 13,
    lineHeight: Int = 19,
    color: Color = MaterialTheme.colorScheme.onSurface,
    fontWeight: FontWeight? = null,
    maxLines: Int = Int.MAX_VALUE,
    modifier: Modifier = Modifier,
    /**
     * 正文里 `@某某` 那一截用什么颜色标出来；null 表示这段正文不做这个处理。
     *
     * 只作用于没有表情图的那一路：一段话里同时有表情和 @ 时，表情那一路要按 inline 占位符的
     * 位置排版，为一个颜色去动它不划算——而且那种消息本来也不常见，@ 少一个颜色不是错。
     */
    mentionColor: Color? = null,
    /**
     * 表情图放大到几倍。1f = 正文大小；聊天气泡里「整条只有表情」的那种传 3f，
     * 一张表情才会被当成图看，而不是被当成一个字符。
     */
    stickerScale: Float = 1f,
    urlColor: Color? = null,
    /** 点正文里的链接时交给谁打开；null 就交给平台默认的 UriHandler。 */
    onOpenUrl: ((String) -> Unit)? = null,
    /** 点正文里的 `@某某` 时交给谁；参数是去掉 `@` 的名字。null 表示只标色不可点。 */
    onMentionClick: ((String) -> Unit)? = null,
    /** 点正文里的包名（com.example.app）时交给谁；null 表示只当普通文字。 */
    onOpenPackage: ((String) -> Unit)? = null,
    /**
     * 长按正文里的链接：把那一截地址交给这个回调（复制链接）。
     *
     * `LinkAnnotation` 只有点击回调，没有长按——长按会一路冒泡到气泡的 `combinedClickable`，
     * 于是「长按链接」变成「长按整条消息」，只能复制全文。给了这个回调，文字层就在按下的点
     * 命中链接时自己接管这一次手势：轻点照旧打开，按满复制。没给时整条路径与以前逐帧一致。
     */
    onCopyLink: ((String) -> Unit)? = null,
) {
    val spans = remember(body) { parseEmotionBody(body) }
    if (spans.none { it is EmotionSpan.Sticker }) {
        val annotated = buildAnnotatedString {
            append(chatBodyStyled(body, mentionColor, onOpenUrl, onMentionClick, onOpenPackage))
            if (urlColor != null && (body.contains("http://") || body.contains("https://"))) {
                ChatUrlPattern.findAll(body).forEach { hit ->
                    addStyle(SpanStyle(color = urlColor), hit.range.first, hit.range.last + 1)
                }
            }
        }
        // 排完版才知道某一下按在哪个字符上；手势 lambda 里读的就是这份 layout。
        val textLayout = remember { mutableStateOf<TextLayoutResult?>(null) }
        val uriHandler = LocalUriHandler.current
        val linkGestures = if (onCopyLink != null) {
            Modifier.chatLinkGestures(body, textLayout, onOpenUrl, onCopyLink, uriHandler)
        } else {
            Modifier
        }
        Text(
            text = annotated,
            fontSize = fontSize.sp,
            lineHeight = lineHeight.sp,
            color = color,
            fontWeight = fontWeight,
            maxLines = maxLines,
            modifier = modifier.then(linkGestures),
            onTextLayout = { textLayout.value = it },
        )
        return
    }
    val document = rememberEmotionDocument(spans, stickerScale)
    Text(
        text = document.annotated,
        inlineContent = document.inline,
        fontSize = fontSize.sp,
        lineHeight = lineHeight.sp,
        color = color,
        fontWeight = fontWeight,
        maxLines = maxLines,
        modifier = modifier,
    )
}

/**
 * 正文里的一截链接：地址，以及它在排版字符串里占的字符区间。
 *
 * 区间与 [body] 的位置一一对应（纯文字那一路每个字符都原样进 `AnnotatedString`），所以
 * `TextLayoutResult` 按坐标算出来的 offset 可以直接拿去比。
 */
private class ChatLinkHit(val url: String, val range: IntRange)

private fun chatLinkHits(body: String): List<ChatLinkHit> =
    ChatUrlPattern.findAll(body).map { ChatLinkHit(it.value, it.range) }.toList()

/**
 * 链接自己的手势：轻点打开，按满复制。
 *
 * 只在按下的那一点确实落在链接上时才接管这一次手势——命中后先把 down 标成已消费，外层气泡的
 * `combinedClickable` 就收不到这一下，长按不会再变成「长按整条消息」弹菜单。按在普通文字上的
 * 每一下都原样冒泡：菜单、列表滚动一点不受影响；手指在链接上划开超过 touchSlop 也立刻放手，
 * 那是滚动而不是长按。
 */
private fun Modifier.chatLinkGestures(
    body: String,
    layout: State<TextLayoutResult?>,
    onOpenUrl: ((String) -> Unit)?,
    onCopyLink: (String) -> Unit,
    uriHandler: UriHandler,
): Modifier = pointerInput(body) {
    val links = chatLinkHits(body)
    if (links.isEmpty()) return@pointerInput
    val open: (String) -> Unit = onOpenUrl ?: { uriHandler.openUri(it) }
    awaitPointerEventScope {
        while (true) {
            val down = awaitFirstDown(requireUnconsumed = true, pass = PointerEventPass.Initial)
            val textLayout = layout.value ?: continue
            val offset = textLayout.getOffsetForPosition(down.position)
            val link = links.firstOrNull { offset in it.range } ?: continue
            down.consume()
            var moved = false
            // 返回 null = 按满了长按时长还在按；返回 true = 提前抬起或划开。
            val held = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                while (true) {
                    val change = awaitPointerEvent(PointerEventPass.Initial)
                        .changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                        moved = true
                        break
                    }
                }
                true
            }
            when {
                moved -> Unit
                held == null -> onCopyLink(link.url)
                else -> open(link.url)
            }
        }
    }
}

/**
 * The character a sticker stands for inside the composer.
 *
 * A composer is a text field, and a text field cannot draw a picture on its own line. Given the
 * token `[偷笑]` it measures five characters, so a caret placed after the sticker lands five
 * characters to the right of a picture one glyph wide — "the caret runs off" is exactly that.
 * Substituting one ideographic space per sticker makes the field measure one picture wide, and the
 * picture is drawn into that measurement, so the caret comes down against its right edge.
 *
 * A space rather than a more descriptive replacement character because its advance is the one thing
 * that is predictable: an ideographic space is one em in every font that carries one.
 */
internal const val EmotionFieldCell: Char = '\u3000'

/**
 * The em the substituted space is given, and therefore the side of the square the sticker is drawn
 * in. A little larger than the line's own text so the sticker reads as a picture at text size.
 */
internal val EmotionFieldCellSize = 18.sp

/** One sticker in the composer's line: which cell of the displayed text it is, and what it shows. */
internal data class EmotionFieldCellPlace(val index: Int, val emotion: Emotion)

/**
 * What the composer's field is laid out from: the body with every sticker replaced by one cell, the
 * cells' positions, and the map that keeps the caret and the selection on the body's own offsets.
 */
internal data class EmotionFieldDisplay(
    /** The body this was made from, so a field reporting the same text can reuse it. */
    val body: String,
    val shown: AnnotatedString,
    val cells: List<EmotionFieldCellPlace>,
    val mapping: OffsetMapping,
)

/**
 * Builds the composer's line out of a body.
 *
 * The line is the body with each sticker standing as one [EmotionFieldCell]; everything else is the
 * body's own words, so the field's measurement of a sticker no longer depends on how long its token
 * happens to be. Offsets stay the body's: [EmotionFieldDisplay.mapping] answers both directions, and
 * a caret inside a token's range is pulled to the nearer edge of the cell, because there is no room
 * in the picture to put a caret in.
 */
internal fun emotionFieldDisplayOf(body: String): EmotionFieldDisplay {
    val spans = parseEmotionBody(body)
    val builder = AnnotatedString.Builder()
    val cells = mutableListOf<EmotionFieldCellPlace>()
    val bodyStarts = IntArray(spans.size)
    val bodyLengths = IntArray(spans.size)
    val shownStarts = IntArray(spans.size)
    val shownLengths = IntArray(spans.size)
    var bodyAt = 0
    var shownAt = 0
    spans.forEachIndexed { index, span ->
        val words = (span as? EmotionSpan.Words)?.text
        val sticker = span as? EmotionSpan.Sticker
        val length = words?.length ?: sticker!!.sourceTokenOrCanonical.length
        bodyStarts[index] = bodyAt
        bodyLengths[index] = length
        shownStarts[index] = shownAt
        if (words != null) {
            builder.append(words)
            shownLengths[index] = words.length
            shownAt += words.length
        } else {
            builder.append(EmotionFieldCell.toString())
            builder.addStyle(SpanStyle(fontSize = EmotionFieldCellSize), shownAt, shownAt + 1)
            cells += EmotionFieldCellPlace(shownAt, sticker!!.emotion)
            shownLengths[index] = 1
            shownAt += 1
        }
        bodyAt += length
    }
    val shownLength = shownAt
    val mapping = object : OffsetMapping {
        override fun originalToTransformed(offset: Int): Int {
            val at = offset.coerceIn(0, body.length)
            spans.forEachIndexed { index, span ->
                val start = bodyStarts[index]
                val end = start + bodyLengths[index]
                if (at < start) return shownStarts[index]
                when (span) {
                    is EmotionSpan.Words -> if (at <= end) return shownStarts[index] + (at - start)
                    is EmotionSpan.Sticker -> if (at < end) {
                        // 光标落在 token 里时贴到图片的一侧：前半在左，后半在右。
                        val half = bodyLengths[index] / 2
                        return if (at - start <= half) shownStarts[index] else shownStarts[index] + 1
                    }
                }
            }
            return shownLength
        }

        override fun transformedToOriginal(offset: Int): Int {
            val at = offset.coerceIn(0, shownLength)
            spans.forEachIndexed { index, span ->
                val start = shownStarts[index]
                val end = start + shownLengths[index]
                if (at < start) return bodyStarts[index]
                when (span) {
                    is EmotionSpan.Words -> if (at <= end) return bodyStarts[index] + (at - start)
                    is EmotionSpan.Sticker -> {
                        if (at <= start) return bodyStarts[index]
                        if (at == end) return bodyStarts[index] + bodyLengths[index]
                    }
                }
            }
            return body.length
        }
    }
    return EmotionFieldDisplay(
        body = body,
        shown = builder.toAnnotatedString(),
        cells = cells,
        mapping = mapping,
    )
}

/**
 * Hands the field the cell text and the map back to the body's offsets.
 *
 * The field keeps editing the body itself: a keystroke, a paste and a backspace are all reported as
 * the token text, not as what is on the line, so nothing here has to translate an edit back. Only
 * drawing and caret placement ever see the cells.
 */
internal class EmotionFieldTransformation(
    private val display: EmotionFieldDisplay,
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        // An IME still composing hands over a text that is longer than the draft; measure that one,
        // so no offset in the map ever points past the text it is used with.
        val current = if (text.text == display.body) display else emotionFieldDisplayOf(text.text)
        return TransformedText(current.shown, current.mapping)
    }
}

/**
 * The sticker panel the composer opens: the last ones picked on top, everything below.
 *
 * A panel rather than a dialog because it belongs to the field it types into — it sits under the
 * composer, the keyboard stays down, and a tap puts the sticker in the draft at once. The two keys
 * that only exist while it is open float in the grid's bottom-right corner: a round × that takes one
 * sticker out, and the send key the caller hands in.
 *
 * [onKeyboard] is kept for the callers that still own a keyboard button of their own; the panel
 * itself no longer draws one — tapping the field is the way back to the keyboard (see the chat
 * screen's focus handling), and a panel that looks like the one in the screenshots has no such row.
 */
@Composable
fun EmotionPicker(
    onPick: (Emotion) -> Unit,
    onDelete: () -> Unit,
    @Suppress("UNUSED_PARAMETER") onKeyboard: () -> Unit,
    modifier: Modifier = Modifier,
    /**
     * 网格右下角那颗粉色「发送」要走的回调；null 时这一格不画（评论区那种没有发送动作的地方）。
     *
     * 走的是调用方自己那个 send，不要在这里另开一条发送路径：引用、@ 名单、失败重发的语义
     * 都在那一侧，面板里再抄一份迟早会跟输入栏对不上。
     */
    onSend: (() -> Unit)? = null,
    /** 发送键能不能按：草稿为空或者正在发的时候画成禁用色，按下去不动作。 */
    canSend: Boolean = true,
    /**
     * How tall the grid gets. The caller passes a share of the room it has rather than a constant:
     * the panel sits under the field in the same column, and a fixed height would push the field
     * off the top of a short screen — which is the bug that made the input box disappear.
     */
    panelHeight: androidx.compose.ui.unit.Dp = 300.dp,
    /**
     * 面板底色；`null` 用主题默认值（`surfaceContainerLow`）。
     *
     * 聊天页传半透明色：表情面板挂在输入栏下面、铺满最底那一块，能透过去才像"浮起来",
     * 一整块实底看上去像页面上多了一页。透明由调用方定，这里只认这个参数。
     */
    background: Color? = null,
) {
    val colors = MaterialTheme.colorScheme
    // 特效表情不进「最近使用」：它们只属于「特效」页签，混进最近那一行会跟普通表情混着用。
    val recent = recentEmotions
        .toList()
        .filter { key -> emotionOf(key)?.key?.startsWith("fx_") != true }
    // 两个页签：全部表情 / 只列那 18 颗带特效的（`fx_` 开头，一发就播对应那段视频）。
    var fxOnly by remember { mutableStateOf(false) }
    val listed = if (fxOnly) EMOTIONS.filter { it.key.startsWith("fx_") } else EMOTIONS
    Column(
        modifier = modifier
            .fillMaxWidth()
            .height(panelHeight)
            .background(background ?: colors.surfaceContainerLow),
    ) {
        // 顶上那两个页签。选中态用主色字 + 底下一条短横线，未选中的是灰字。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PickerTab(
                text = stringResource(Res.string.ep_tab_all),
                selected = !fxOnly,
                onClick = { fxOnly = false },
            )
            PickerTab(
                text = stringResource(Res.string.ep_tab_fx),
                selected = fxOnly,
                onClick = { fxOnly = true },
            )
        }
        // 页签与下面内容之间那条分割线（用户要求「最近使用上面加个分割横线」）。
        HorizontalDivider(
            modifier = Modifier.padding(top = 8.dp),
            thickness = 0.5.dp,
            color = colors.outlineVariant.copy(alpha = 0.6f),
        )
        // 最近使用只在「表情」页签里出现：特效页签本来就是那 18 颗的固定清单。
        if (!fxOnly && recent.isNotEmpty()) {
            SectionHeader(
                title = stringResource(Res.string.ep_recent),
                action = stringResource(Res.string.ep_dress_up),
            )
            // 一行八格正好铺满：最近那颗在最左，不横向滚动（横滑的话第八颗以后永远看不见）。
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                recent.forEach { key ->
                    val emotion = emotionOf(key)
                    if (emotion == null) {
                        Spacer(Modifier.weight(1f))
                    } else {
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.Center,
                        ) {
                            EmotionCell(emotion = emotion, onPick = { onPick(emotion) })
                        }
                    }
                }
                // 不满八颗时把剩下的格子占住，否则前几颗会被拉成一样大的巨图。
                repeat((RECENT_LIMIT - recent.size).coerceAtLeast(0)) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
        SectionLabel(
            if (fxOnly) stringResource(Res.string.ep_tab_fx) else stringResource(Res.string.ep_all),
            top = if (!fxOnly && recent.isNotEmpty()) 6.dp else 10.dp,
        )
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            // 特效那一页格子更大（56dp、一排五颗）：那 18 张图是整段光效截出来的，
            // 小格子里看不清画的是什么；普通表情仍是 40dp 一排八颗。
            val cell = if (fxOnly) FxCell else PickerCell
            val columns = if (fxOnly) 5 else 8
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                // **固定四行**：再多也只是滚动，不再把面板撑高（用户要求「只需要 4 行」）。
                // 行距给到 8dp，格子之间不再挤成一坨。
                modifier = Modifier
                    .fillMaxWidth()
                    .height(cell * PickerRows + PickerRowGap * (PickerRows - 1))
                    .align(Alignment.TopStart),
                contentPadding = PaddingValues(start = 8.dp, end = 8.dp),
                verticalArrangement = Arrangement.spacedBy(PickerRowGap),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                gridItems(listed, key = { it.key }) { emotion ->
                    EmotionCell(emotion = emotion, onPick = { onPick(emotion) }, size = cell)
                }
            }
            // 右下角那两个浮动钮：一个是删掉最后一颗，一个是把草稿发出去。
            // 删的是一整颗 token，不是半个 "[偷"——见 dropLastSticker。
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(50))
                        .background(colors.surfaceContainerHighest)
                        .clickable(onClickLabel = stringResource(Res.string.chat_switch_keyboard), onClick = onKeyboard),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Keyboard,
                        contentDescription = stringResource(Res.string.chat_switch_keyboard),
                        modifier = Modifier.size(15.dp),
                        tint = colors.onSurfaceVariant,
                    )
                }
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(50))
                        .background(colors.surfaceContainerHighest)
                        .clickable(onClickLabel = stringResource(Res.string.ep_delete_last), onClick = onDelete),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(Res.string.ep_delete_last),
                        modifier = Modifier.size(15.dp),
                        tint = colors.onSurfaceVariant,
                    )
                }
                if (onSend != null) {
                    Text(
                        text = stringResource(Res.string.ep_send),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (canSend) Color.White else colors.outline,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(RoundedCornerShape(percent = 50))
                            .background(
                                if (canSend) EmotionSendPink else colors.surfaceContainerHighest,
                            )
                            .clickable(
                                enabled = canSend,
                                onClickLabel = stringResource(Res.string.ep_send),
                                onClick = onSend,
                            )
                            .padding(horizontal = 20.dp, vertical = 7.dp),
                    )
                }
            }
        }
    }
}

/** 表情面板里那一格多大、一次显示几行：两者一起决定面板高度，改一个就要看另一个。 */
private val PickerCell = 40.dp

/** 「特效」那一页的格子：比普通表情大一圈，图里的光效才看得出是什么。 */
private val FxCell = 56.dp
private const val PickerRows = 4
private val PickerRowGap = 8.dp

/** 顶上那两个页签：选中的是主色 + 底下一条短横线，未选中是灰字。 */
@Composable
private fun PickerTab(text: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) colors.onSurface else colors.outline,
        )
        Box(
            modifier = Modifier
                .padding(top = 3.dp)
                .width(16.dp)
                .height(2.dp)
                .clip(RoundedCornerShape(1.dp))
                .background(if (selected) colors.primary else Color.Transparent),
        )
    }
}

/** 表情面板右下角那颗「发送」的颜色：截图里是粉的，不跟主题走。 */
private val EmotionSendPink = Color(0xFFFE2C55)

/** 「最近使用 + 装扮 >」那样的一行：左边标题，右边一个灰字入口。 */
@Composable
private fun SectionHeader(title: String, action: String?) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 12.dp, top = 10.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = title, fontSize = 11.sp, lineHeight = 14.sp, color = colors.outline)
        Spacer(Modifier.weight(1f))
        if (action != null) {
            Text(text = action, fontSize = 11.sp, lineHeight = 14.sp, color = colors.outline)
        }
    }
}

/** "最近使用" / "全部表情": the two headings the panel is split by. */
@Composable
private fun SectionLabel(text: String, top: androidx.compose.ui.unit.Dp) {
    Text(
        text = text,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        color = MaterialTheme.colorScheme.outline,
        modifier = Modifier.padding(start = 14.dp, top = top, bottom = 4.dp),
    )
}

/**
 * One sticker in a grid: the picture, and nothing else — a name under it would double the row.
 *
 * [size] 是格子边长：普通表情 40dp，特效那一页给到 56dp（图大一圈才看得出是哪一段光效）。
 */
@Composable
private fun EmotionCell(
    emotion: Emotion,
    onPick: () -> Unit,
    size: androidx.compose.ui.unit.Dp = 40.dp,
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onPick),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(emotion.resource),
            contentDescription = stringResource(emotion.displayRes),
            modifier = Modifier.size(30.dp),
        )
    }
}
