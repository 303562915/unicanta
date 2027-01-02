package io.github.samolego.canta.ui.screen

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import io.github.samolego.canta.data.community.PostComment
import io.github.samolego.canta.data.community.PostReplyDraftStore
import io.github.samolego.canta.testing.MemoryStorage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PostReplyEditorTest {
    private val owner = "account-a"
    private val postId = 42L
    private val firstTarget = PostComment(id = 9L, postId = postId, author = "原作者", body = "对方正文")
    private val secondTarget = PostComment(id = 11L, postId = postId, author = "另一位作者")
    private val drafts = PostReplyDraftStore(MemoryStorage())

    @Test
    fun replyTargetDoesNotEnterEditableTextOrSubmittedBody() {
        val editor = newEditor()
        editor.show(firstTarget)

        assertEquals("", editor.value.text)
        assertNull(editor.submission())
        editor.edit(TextFieldValue(" 我的正文 "))

        val sent = assertNotNull(editor.submission())
        assertEquals(postId, sent.postId)
        assertEquals(firstTarget.id, sent.targetId)
        assertEquals("我的正文", sent.body)
    }

    @Test
    fun successfulSendAfterDismissClearsOnlyTheSubmittedDraft() {
        drafts.save(owner, postId, body = "主题草稿")
        drafts.save(owner, postId, secondTarget.id, "另一楼草稿")
        val editor = newEditor()
        editor.choose(firstTarget)
        editor.edit(TextFieldValue("发出成功的楼层回复"))
        val sent = assertNotNull(editor.submission())

        editor.dismiss()
        sent.onSuccess()

        assertFalse(editor.open)
        assertNull(editor.target)
        assertEquals("", drafts.load(owner, postId, firstTarget.id))
        assertEquals("主题草稿", drafts.load(owner, postId))
        assertEquals("另一楼草稿", drafts.load(owner, postId, secondTarget.id))
    }

    @Test
    fun reopenPreservesDraftWithIdenticalTextWhenOldSendSucceeds() {
        val editor = newEditor()
        editor.show(firstTarget)
        editor.edit(TextFieldValue("重开的草稿"))
        val sent = assertNotNull(editor.submission())

        editor.dismiss()
        editor.show(firstTarget)
        sent.onSuccess()

        assertTrue(editor.open)
        assertEquals(firstTarget, editor.target)
        assertEquals("重开的草稿", editor.value.text)
        assertEquals("重开的草稿", drafts.load(owner, postId, firstTarget.id))
    }

    @Test
    fun resumeComposerWithoutDraftReturnsToTopic() {
        val editor = newEditor()
        editor.show(firstTarget)
        editor.dismiss()

        editor.show()

        assertTrue(editor.open)
        assertNull(editor.target)
        assertEquals("", editor.value.text)
    }

    @Test
    fun resumeComposerWithDraftKeepsReplyTarget() {
        val editor = newEditor()
        editor.show(firstTarget)
        editor.edit(TextFieldValue("楼层回复草稿"))
        editor.dismiss()

        editor.show()

        assertTrue(editor.open)
        assertEquals(firstTarget, editor.target)
        assertEquals("楼层回复草稿", editor.value.text)
    }

    @Test
    fun disposedEditorCannotClearDraftAfterSamePostOpensInNewEditor() {
        val departedEditor = newEditor()
        departedEditor.show(firstTarget)
        departedEditor.edit(TextFieldValue("新页面应保留的草稿"))
        val sent = assertNotNull(departedEditor.submission())
        departedEditor.dispose()

        val reopenedEditor = newEditor()
        reopenedEditor.show(firstTarget)
        assertEquals("新页面应保留的草稿", reopenedEditor.value.text)

        sent.onSuccess()

        assertTrue(reopenedEditor.open)
        assertEquals(firstTarget, reopenedEditor.target)
        assertEquals("新页面应保留的草稿", reopenedEditor.value.text)
        assertEquals("新页面应保留的草稿", drafts.load(owner, postId, firstTarget.id))
    }

    @Test
    fun lateSuccessCannotEraseTextEditedAfterSubmission() {
        val editor = newEditor()
        editor.show()
        editor.edit(TextFieldValue("发送时的正文"))
        val sent = assertNotNull(editor.submission())
        editor.edit(TextFieldValue("改写中的正文"))

        sent.onSuccess()

        assertTrue(editor.open)
        assertEquals("改写中的正文", editor.value.text)
        assertEquals("改写中的正文", drafts.load(owner, postId))
    }

    @Test
    fun lateSuccessCleansOldDraftWithoutClosingAnotherReply() {
        val editor = newEditor()
        editor.show(firstTarget)
        editor.edit(TextFieldValue("发出中的回复"))
        val sent = assertNotNull(editor.submission())

        editor.choose(secondTarget)
        editor.edit(TextFieldValue("第二楼的回复"))
        sent.onSuccess()

        assertTrue(editor.open)
        assertEquals(secondTarget, editor.target)
        assertEquals("第二楼的回复", editor.value.text)
        assertEquals("", drafts.load(owner, postId, firstTarget.id))
        assertEquals("第二楼的回复", drafts.load(owner, postId, secondTarget.id))
    }

    @Test
    fun revisitingReplyDraftProtectsItEvenAfterSwitchingAwayAgain() {
        val editor = newEditor()
        editor.show(firstTarget)
        editor.edit(TextFieldValue("旧目标重开的草稿"))
        val sent = assertNotNull(editor.submission())

        editor.choose(secondTarget)
        editor.show(firstTarget)
        editor.choose(secondTarget)
        sent.onSuccess()

        assertTrue(editor.open)
        assertEquals(secondTarget, editor.target)
        assertEquals("旧目标重开的草稿", drafts.load(owner, postId, firstTarget.id))
    }

    @Test
    fun clearingReplyTargetMovesCurrentTextAndSelectionToTopic() {
        val editor = newEditor()
        editor.show(firstTarget)
        val current = TextFieldValue("改回主楼的正文", TextRange(2))
        editor.edit(current)
        val sent = assertNotNull(editor.submission())

        editor.clearTarget()
        sent.onSuccess()

        assertTrue(editor.open)
        assertNull(editor.target)
        assertNull(editor.pendingSwitch)
        assertEquals(current, editor.value)
        assertEquals(0L, assertNotNull(editor.submission()).targetId)
        assertEquals(current.text, drafts.load(owner, postId))
        assertEquals("", drafts.load(owner, postId, firstTarget.id))
    }

    @Test
    fun clearingTargetWithExistingTopicDraftAllowsCancelOrKeepingBothDrafts() {
        drafts.save(owner, postId, body = "独立的主题草稿")
        val editor = newEditor()
        editor.choose(firstTarget)
        val original = TextFieldValue("独立的评论草稿", TextRange(1))
        editor.edit(original)

        editor.clearTarget()
        val request = assertNotNull(editor.pendingSwitch)
        assertNull(request.target)
        assertTrue(request.hasDestinationDraft)
        editor.cancelSwitch()
        assertEquals(firstTarget, editor.target)
        assertEquals(original, editor.value)

        editor.clearTarget()
        editor.confirmSwitch()
        assertNull(editor.target)
        assertEquals("独立的主题草稿", editor.value.text)
        assertEquals(original.text, drafts.load(owner, postId, firstTarget.id))
    }

    @Test
    fun confirmingConflictReplacesDestinationWithCurrentDraft() {
        drafts.save(owner, postId, body = "目标已有草稿")
        val editor = newEditor()
        editor.choose(firstTarget)
        editor.edit(TextFieldValue("要移到主题的草稿"))

        editor.clearTarget()
        editor.confirmSwitch(keepCurrentText = true)

        assertNull(editor.target)
        assertNull(editor.pendingSwitch)
        assertEquals("要移到主题的草稿", editor.value.text)
        assertEquals("要移到主题的草稿", drafts.load(owner, postId))
        assertEquals("", drafts.load(owner, postId, firstTarget.id))
    }

    @Test
    fun delayedSuccessDoesNotCancelPendingSwitch() {
        val editor = newEditor()
        editor.show(firstTarget)
        editor.edit(TextFieldValue("等待处理的草稿"))
        val sent = assertNotNull(editor.submission())
        editor.show(secondTarget)

        sent.onSuccess()

        assertTrue(editor.open)
        assertEquals(secondTarget, assertNotNull(editor.pendingSwitch).target)
        assertEquals("等待处理的草稿", editor.value.text)
    }

    @Test
    fun appendToDraftCountsBackendCharactersAsCodePointsAfterTrimming() {
        val body = "  " + "🚀".repeat(4000) + "  "
        val editor = newEditor(maxLength = 10_000)

        assertTrue(editor.appendToDraft(null, body))
        assertEquals(body, editor.value.text)
        assertEquals(TextRange(body.length), editor.value.selection)
    }

    @Test
    fun appendToDraftRejectsOverFourThousandCodePointsEvenWhenUtf16LimitAllowsIt() {
        val editor = newEditor(maxLength = 10_000)

        assertFalse(editor.appendToDraft(firstTarget, "🚀".repeat(4001)))
        assertFalse(editor.open)
        assertNull(editor.target)
        assertEquals("", editor.value.text)
    }

    @Test
    fun appendToDraftCountsTheBlankLineSeparatorTowardTheReplyLimit() {
        val editor = newEditor(maxLength = 10_000)
        val existing = "🚀".repeat(3998)

        assertTrue(editor.appendToDraft(firstTarget, existing))
        assertFalse(editor.appendToDraft(firstTarget, "x"))
        assertEquals(existing, editor.value.text)
    }

    @Test
    fun appendToDraftStillHonorsTheUtf16MaxLength() {
        val editor = newEditor(maxLength = 5)

        assertFalse(editor.appendToDraft(firstTarget, "123456"))
        assertFalse(editor.open)
        assertNull(editor.target)
        assertEquals("", editor.value.text)
    }

    @Test
    fun ordinaryInputAndPasteStopAtFourThousandBackendCodePoints() {
        val editor = newEditor(maxLength = 8_000)
        val mixed = "a".repeat(3_000) + "🚀".repeat(1_001)

        editor.edit(TextFieldValue(mixed))

        assertEquals("a".repeat(3_000) + "🚀".repeat(1_000), editor.value.text)
        assertEquals(4_000, postReplyCodePointCount(editor.value.text))
        assertEquals(TextRange(editor.value.text.length), editor.value.selection)
    }

    @Test
    fun ordinaryInputKeepsOuterWhitespaceOutsideTheTrimmedBodyLimit() {
        val body = "  " + "🚀".repeat(4_000) + "  "
        val editor = newEditor(maxLength = 10_000)
        val composing = TextFieldValue(
            text = "$body🚀",
            selection = TextRange(body.length + 2),
            composition = TextRange(body.length, body.length + 2),
        )

        editor.edit(composing)

        assertEquals(body, editor.value.text)
        assertEquals(TextRange(body.length), editor.value.selection)
        assertNull(editor.value.composition)
        assertEquals(body, drafts.load(owner, postId))
    }

    @Test
    fun ordinaryInputNeverLeavesHalfOfASurrogatePairAtTheUtf16Limit() {
        val editor = newEditor(maxLength = 5)

        editor.edit(TextFieldValue("1234🚀"))

        assertEquals("1234", editor.value.text)
        assertEquals(TextRange(4), editor.value.selection)
    }

    @Test
    fun reopeningTruncatesAnOversizedLegacyDraftBeforeEditing() {
        drafts.save(owner, postId, firstTarget.id, "a".repeat(4_001))
        val editor = newEditor(maxLength = 8_000)

        editor.show(firstTarget)

        assertEquals("a".repeat(4_000), editor.value.text)
        assertNotNull(editor.submission())
    }

    private fun newEditor(maxLength: Int = 500): PostReplyEditor =
        PostReplyEditor(owner, postId, drafts, maxLength)

    private fun PostReplyEditor.choose(next: PostComment) {
        show(next)
        if (pendingSwitch != null) confirmSwitch()
    }
}
