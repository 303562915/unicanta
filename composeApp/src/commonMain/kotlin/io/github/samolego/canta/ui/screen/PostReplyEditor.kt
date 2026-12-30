package io.github.samolego.canta.ui.screen

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import io.github.samolego.canta.data.community.PostComment
import io.github.samolego.canta.data.community.PostReplyDraftStore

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
        val text = next.text.take(maxLength)
        val limited = if (text == next.text) next else next.copy(
            text = text,
            selection = TextRange(
                next.selection.start.coerceIn(0, text.length),
                next.selection.end.coerceIn(0, text.length),
            ),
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
        if (postId <= 0L || body.isEmpty()) return null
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
        val text = readBody(targetId).take(maxLength)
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
