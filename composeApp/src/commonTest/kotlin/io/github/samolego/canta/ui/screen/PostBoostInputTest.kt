package io.github.samolego.canta.ui.screen

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import io.github.samolego.canta.ui.component.emotionFieldDisplayOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PostBoostInputTest {
    private fun length(text: String) = boostInputLength(emotionFieldDisplayOf(text))

    @Test
    fun sixteenVisibleCharactersFitAndTheNextOneBecomesAReply() {
        val body = "字".repeat(14) + "🚀[666]"
        assertEquals(BoostInputLength(visible = 16, raw = 20), length(body))
        assertFalse(length(body).asReply)
        assertTrue(length(body + "🌟").asReply)
    }

    @Test
    fun stickerTokensRespectTheStoredCodePointLimitEvenWhenThereIsRoomOnScreen() {
        val body = "[666]".repeat(8)
        assertEquals(BoostInputLength(visible = 8, raw = 40), length(body))
        assertFalse(length(" $body ").asReply)
        assertTrue(length(body + "好").asReply)
        assertEquals(BoostInputLength(visible = 5, raw = 5), length("[xyz]"))
    }

    @Test
    fun insertingAStickerPreservesBothSidesAndNeverSplitsASticker() {
        val inside = TextFieldValue("A[666]B", TextRange(3))
        assertEquals(TextFieldValue("A[666][6]B", TextRange(9)), inside.replaceBoostSelection("[6]"))
        val reversed = inside.copy(selection = TextRange(5, 2))
        assertEquals(TextFieldValue("A[6]B", TextRange(4)), reversed.replaceBoostSelection("[6]"))
    }

    @Test
    fun panelBackspaceRemovesOneStickerOrUnicodeCharacterAtTheCaret() {
        val draft = TextFieldValue("A🚀[666]B", TextRange(8))
        val withoutSticker = draft.boostBackspace()
        assertEquals(TextFieldValue("A🚀B", TextRange(3)), withoutSticker)
        assertEquals(TextFieldValue("AB", TextRange(1)), withoutSticker.boostBackspace())
        assertEquals(TextFieldValue("AB", TextRange(1)), draft.copy(selection = TextRange(1, 8)).boostBackspace())
        val atStart = draft.copy(selection = TextRange.Zero)
        assertEquals(atStart, atStart.boostBackspace())
    }

    @Test
    fun keyboardDeletionFromEitherSideOfAStickerRemovesTheWholeToken() {
        val draft = TextFieldValue("A[666]B", TextRange(6))
        val expected = TextFieldValue("AB", TextRange(1))
        assertEquals(expected, draft.boostImeEdit(TextFieldValue("A[666B", TextRange(5))))
        val beforeSticker = draft.copy(selection = TextRange(1))
        assertEquals(expected, beforeSticker.boostImeEdit(TextFieldValue("A666]B", TextRange(1))))
        assertEquals(draft, draft.boostImeEdit(draft.copy(selection = TextRange(3))))
    }

    @Test
    fun insertingABracketBeforeAStickerKeepsTheStickerAndCaret() {
        val draft = TextFieldValue("A[666]B", TextRange(2))
        val edited = TextFieldValue("A[[666]B", TextRange(2))
        assertEquals(edited, draft.boostImeEdit(edited))
    }

    @Test
    fun replacingAStickerWithAnotherStickerKeepsTheNewTokenAndCaret() {
        val draft = TextFieldValue("A[666]B", TextRange(6))
        val edited = TextFieldValue("A[OK]B", TextRange(5))
        assertEquals(edited, draft.boostImeEdit(edited))
    }

    @Test
    fun anOverlappingStickerReplacementNeverSwallowsTheRemainingText() {
        val draft = TextFieldValue("A[666]B", TextRange(6))
        val trailingText = TextFieldValue("A[6]66]B", TextRange(4))
        assertEquals(trailingText, draft.boostImeEdit(trailingText))

        val twoNewTokens = TextFieldValue("A[6][OK]B", TextRange(8))
        assertEquals(twoNewTokens, draft.boostImeEdit(twoNewTokens))
    }

    @Test
    fun replacingASpanAcrossTwoStickersUsesOnlyTheInsertedText() {
        val draft = TextFieldValue("A[666][OK]B", TextRange(10))
        assertEquals(
            TextFieldValue("A你B", TextRange(2)),
            draft.boostImeEdit(TextFieldValue("A你B", TextRange(2))),
        )

        val narrowed = TextFieldValue("A[6]B", TextRange(4))
        assertEquals(narrowed, draft.boostImeEdit(narrowed))
    }

    @Test
    fun ordinaryTextInsertedInsideAStickerReplacesTheWholeSticker() {
        val draft = TextFieldValue("A[666]B", TextRange(4))
        assertEquals(
            TextFieldValue("AxB", TextRange(2)),
            draft.boostImeEdit(TextFieldValue("A[666x]B", TextRange(6))),
        )
        assertEquals(
            TextFieldValue("A777B", TextRange(4)),
            draft.boostImeEdit(TextFieldValue("A[777]B", TextRange(5))),
        )
    }

    @Test
    fun anActiveImeCompositionIsNotRewritten() {
        val draft = TextFieldValue("A[666]B", TextRange(6))
        val composing = TextFieldValue("A[666B", TextRange(5), composition = TextRange(1, 5))
        assertEquals(composing, draft.boostImeEdit(composing))
    }

    @Test
    fun anImeCompositionRemembersTheDraftBeforeTheStickerWasSplit() {
        val draft = TextFieldValue("A[666]B", TextRange(6))
        val composing = TextFieldValue("A[666B", TextRange(5), composition = TextRange(1, 5))
        val active = BoostImeState(draft).edit(composing)
        assertEquals(composing, active.value)
        assertEquals(draft.text, active.compositionBaseText)

        val committed = active.edit(TextFieldValue("A[666B", TextRange(5)))
        assertEquals(TextFieldValue("AB", TextRange(1)), committed.value)
        assertNull(committed.compositionBaseText)
    }

    @Test
    fun cancellingAnImeCompositionRestoresTheOriginalDraft() {
        val draft = TextFieldValue("A[666]B", TextRange(6))
        val composing = TextFieldValue("A[666B", TextRange(5), composition = TextRange(1, 5))
        val active = BoostImeState(draft).edit(composing)

        val cancelled = active.edit(draft)
        assertEquals(draft, cancelled.value)
        assertNull(cancelled.compositionBaseText)
    }

    @Test
    fun endingACompositionWithASelectionStillRepairsTheDamagedSticker() {
        val draft = TextFieldValue("A[666]B", TextRange(6))
        val composing = TextFieldValue("A[666B", TextRange(6), composition = TextRange(1, 5))
        val active = BoostImeState(draft).edit(composing)

        val committed = active.edit(TextFieldValue("A[666B", TextRange(0, 6)))
        assertEquals(TextFieldValue("AB", TextRange(0, 2)), committed.value)
        assertNull(committed.compositionBaseText)
    }

    @Test
    fun aDamagedStickerCanBeReplacedByTheCommittedCompositionText() {
        val draft = TextFieldValue("A[666]B", TextRange(6))
        val composing = TextFieldValue("A[6ni66]B", TextRange(5), composition = TextRange(2, 5))
        val active = BoostImeState(draft).edit(composing)
        assertEquals(composing, active.value)
        assertEquals(draft.text, active.compositionBaseText)

        val committed = active.edit(TextFieldValue("A你B", TextRange(2)))
        assertEquals(TextFieldValue("A你B", TextRange(2)), committed.value)
        assertNull(committed.compositionBaseText)
    }

    @Test
    fun ordinaryImeCompositionNextToAStickerKeepsTheSticker() {
        val draft = TextFieldValue("A[666]B", TextRange(6))
        val composing = TextFieldValue("A[666]niB", TextRange(8), composition = TextRange(6, 8))
        val active = BoostImeState(draft).edit(composing)
        assertEquals(composing, active.value)
        assertEquals(draft.text, active.compositionBaseText)

        val committed = active.edit(TextFieldValue("A[666]你B", TextRange(7)))
        assertEquals(TextFieldValue("A[666]你B", TextRange(7)), committed.value)
        assertNull(committed.compositionBaseText)
    }
}
