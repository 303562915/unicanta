package io.github.samolego.canta.ui.screen

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import io.github.samolego.canta.data.community.PostComment
import io.github.samolego.canta.data.community.PostReplyDraftStore

private const val POST_REPLY_BODY_CODE_POINT_LIMIT = 4000

internal fun postReplyCodePointCount(value: String): Int =
    value.indices.count { index ->
        index == 0 || !value[index].isLowSurrogate() || !value[index - 1].isHighSurrogate()
    }

/**
 * Applies both client field limits without splitting a surrogate pair.
 *
 * The backend counts the trimmed body as Unicode code points, while Compose limits
 * the stored draft by UTF-16 code units. Keep the longest prefix accepted by both.
 */
internal fun limitPostReplyText(value: String, maxLength: Int): String {
    if (maxLength <= 0 || value.isEmpty()) return ""
    var utf16End = minOf(value.length, maxLength)
    if (
        utf16End in 1 until value.length &&
        value[utf16End - 1].isHighSurrogate() &&
        value[utf16End].isLowSurrogate()
    ) {
        utf16End--
    }

    var index = 0
    var codePointIndex = 0
    var firstContent = -1
    var lastContent = -1
    var lastValidEnd = 0
    while (index < utf16End) {
        val next = if (
            index + 1 < utf16End &&
            value[index].isHighSurrogate() &&
            value[index + 1].isLowSurrogate()
        ) {
            index + 2
        } else {
            index + 1
        }
        if (!value[index].isWhitespace()) {
            if (firstContent < 0) firstContent = codePointIndex
            lastContent = codePointIndex
        }
        if (
            firstContent >= 0 &&
            lastContent - firstContent + 1 > POST_REPLY_BODY_CODE_POINT_LIMIT
        ) break
        lastValidEnd = next
        index = next
        codePointIndex++
    }
    return value.substring(0, lastValidEnd)
}

internal class PostReplyEditor(
    private val owner: String,
    private val postId: Long,
    drafts: PostReplyDraftStore?,
    private val maxLength: Int,
) {
    private val draftStore = drafts?.takeIf { owner.isNotBlank() }
    private class TemporaryDraft(val body: String)

    private val temporaryDrafts = mutableMapOf<Long, TemporaryDraft>()
    private val draftVisits = mutableMapOf<Long, Any>()
    private var textVersion = 0L
    private var disposed = false
    private val targetId: Long get() = target?.id ?: 0L

    var target by mutableStateOf<PostComment?>(null)
        private set
    var value by mutableStateOf(readValue(0L))
        private set
    var open by mutableStateOf(false)
        private set
    var pendingSwitch by mutableStateOf<PostReplyTargetSwitch?>(null)
        private set

    fun show() {
        show(target.takeIf { value.text.isNotBlank() })
    }

    fun show(next: PostComment?) {
        if ((next?.id ?: 0L) != targetId && value.text.isNotBlank()) {
            requestSwitch(next)
            return
        }
        pendingSwitch = null
        switchTo(next)
        openEditor()
    }

    /** 显式转回复或引用 Boost 时，追加到目标草稿。普通回复仍只切换目标。 */
    fun appendToDraft(next: PostComment?, text: String): Boolean {
        val id = next?.id ?: 0L
        val draft = if (id == targetId) value.text else readBody(id)
        val combined = if (draft.isBlank()) text else "$draft\n\n$text"
        if (limitPostReplyText(combined, maxLength) != combined) return false

        pendingSwitch = null
        switchTo(next)
        edit(TextFieldValue(combined, TextRange(combined.length)))
        openEditor()
        return true
    }

    fun dismiss() {
        open = false
    }

    fun dispose() {
        disposed = true
    }

    fun cancelSwitch() {
        pendingSwitch = null
    }

    fun confirmSwitch(keepCurrentText: Boolean = false) {
        val request = pendingSwitch ?: return
        pendingSwitch = null
        if (keepCurrentText) {
            retargetKeepingContent(request.target)
        } else {
            switchTo(request.target)
        }
        openEditor()
    }

    fun clearTarget() {
        if (target == null) return
        if (value.text.isBlank()) {
            pendingSwitch = null
            switchTo(null)
        } else if (hasDraft(0L)) {
            requestSwitch(null)
        } else {
            pendingSwitch = null
            retargetKeepingContent(null)
        }
    }

    fun edit(next: TextFieldValue) {
        val text = limitPostReplyText(next.text, maxLength)
        val limited = if (text == next.text) next else next.copy(
            text = text,
            // 空草稿首次粘贴被截断时，默认零选区应落到保留文本末尾。
            selection = if (value.text.isEmpty() && next.selection == TextRange.Zero) {
                TextRange(text.length)
            } else {
                TextRange(
                    next.selection.start.coerceIn(0, text.length),
                    next.selection.end.coerceIn(0, text.length),
                )
            },
            composition = null,
        )
        if (value.text != limited.text) {
            textVersion++
            save(targetId, limited.text)
        }
        value = limited
    }

    fun submission(): PostReplySubmission? {
        val body = value.text.trim()
        if (
            postId <= 0L ||
            body.isEmpty() ||
            value.text.length > maxLength ||
            postReplyCodePointCount(body) > POST_REPLY_BODY_CODE_POINT_LIMIT
        ) return null
        val sentTargetId = targetId
        val sentVersion = textVersion
        val sentVisit = draftVisits[sentTargetId]
        val clear = clearSubmittedDraft(sentTargetId)
        return PostReplySubmission(postId, sentTargetId, body) success@{
            if (disposed) return@success
            if (draftVisits[sentTargetId] !== sentVisit) return@success
            val sameTarget = sentTargetId == targetId
            if (sameTarget && (textVersion != sentVersion || pendingSwitch != null)) return@success
            clear()
            if (sameTarget) {
                switchTo(null, forceRead = true)
                dismiss()
            }
        }
    }

    private fun openEditor() {
        if (!open) draftVisits[targetId] = Any()
        open = true
    }

    private fun requestSwitch(next: PostComment?) {
        pendingSwitch = PostReplyTargetSwitch(next, hasDraft(next?.id ?: 0L))
    }

    private fun hasDraft(id: Long): Boolean = readBody(id).isNotBlank()

    private fun retargetKeepingContent(next: PostComment?) {
        val previousId = targetId
        val carried = value.copy(composition = null)
        switchTo(next, carried = carried)
        if (targetId != previousId) {
            save(targetId, carried.text)
            save(previousId, "")
        }
    }

    private fun switchTo(next: PostComment?, forceRead: Boolean = false, carried: TextFieldValue? = null) {
        val nextId = next?.id ?: 0L
        if (nextId != targetId) draftVisits[nextId] = Any()
        if (forceRead || nextId != targetId) {
            value = carried ?: readValue(nextId)
            textVersion++
        }
        target = next
    }

    private fun readBody(id: Long): String = draftStore?.load(owner, postId, id) ?: temporaryDrafts[id]?.body.orEmpty()

    private fun readValue(targetId: Long): TextFieldValue {
        val text = limitPostReplyText(readBody(targetId), maxLength)
        return TextFieldValue(text, TextRange(text.length))
    }

    private fun save(targetId: Long, text: String) {
        if (draftStore != null) {
            draftStore.save(owner, postId, targetId, text)
        } else if (text.isBlank()) {
            temporaryDrafts.remove(targetId)
        } else if (temporaryDrafts[targetId]?.body != text) {
            temporaryDrafts[targetId] = TemporaryDraft(text)
        }
    }

    private fun clearSubmittedDraft(id: Long): () -> Unit {
        draftStore?.let { return it.clearOnSuccess(owner, postId, id) }
        val submitted = temporaryDrafts[id]
        return { if (temporaryDrafts[id] === submitted) temporaryDrafts.remove(id) }
    }
}

internal data class PostReplyTargetSwitch(val target: PostComment?, val hasDestinationDraft: Boolean)

internal data class PostReplySubmission(
    val postId: Long,
    val targetId: Long,
    val body: String,
    val onSuccess: () -> Unit,
)
