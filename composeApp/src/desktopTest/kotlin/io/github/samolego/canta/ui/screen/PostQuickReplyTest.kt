package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.data.community.PostComment
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.chat_send
import io.github.samolego.canta.generated.resources.chat_sending
import io.github.samolego.canta.generated.resources.ct_emoji
import io.github.samolego.canta.generated.resources.ct_hide_emoji
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalTestApi::class)
class PostQuickReplyTest {
    private val postId = 42L
    private val target = PostComment(id = 17L, postId = postId, author = "别人", body = "对方评论的原文")
    private val replyContext = "回复 #4 · ${target.author}"
    private val typedText = "这是我自己的回复。"

    @Test
    fun replyContextStaysOutOfTheDraftAndRetryKeepsTheTypedText() = runComposeUiTest {
        val editor = newEditor()
        editor.show(target)
        var sending by mutableStateOf(false)
        var sendLabel = ""
        var sendingLabel = ""
        var dismissals = 0
        val submissions = mutableListOf<PostReplySubmission>()

        setContent {
            MaterialTheme {
                val localizedSendLabel = stringResource(Res.string.chat_send)
                val localizedSendingLabel = stringResource(Res.string.chat_sending)
                SideEffect {
                    sendLabel = localizedSendLabel
                    sendingLabel = localizedSendingLabel
                }
                Box(Modifier.size(width = 320.dp, height = 300.dp)) {
                    if (editor.open) {
                        PostQuickReply(
                            value = editor.value,
                            onValueChange = editor::edit,
                            sending = sending,
                            onSend = {
                                submissions += assertNotNull(editor.submission())
                                sending = true
                            },
                            onExpand = {},
                            onDismiss = {
                                dismissals++
                                editor.dismiss()
                            },
                            replyContextLabel = replyContext,
                        )
                    }
                }
            }
        }

        val field = onNodeWithTag(PostQuickReplyInputTag)
        fun editableText(): String =
            field.fetchSemanticsNode().config[SemanticsProperties.EditableText].text

        onNodeWithText(replyContext).assertIsDisplayed()
        assertEquals("", editableText())
        onNodeWithText(target.body).assertDoesNotExist()
        var currentSendLabel = ""
        runOnIdle { currentSendLabel = sendLabel }
        val sendButton = onNodeWithText(currentSendLabel)
        sendButton.assertIsNotEnabled()

        field.performTextInput(typedText)
        assertEquals(typedText, editableText())

        sendButton.assertIsEnabled().performClick()
        onNodeWithContentDescription(sendingLabel).assertIsNotEnabled()
        runOnIdle {
            val submission = submissions.single()
            assertEquals(postId, submission.postId)
            assertEquals(target.id, submission.targetId)
            assertEquals(typedText, submission.body)
            assertEquals(typedText, editor.value.text)
            assertEquals(0, dismissals)
            sending = false
        }

        assertEquals(typedText, editableText())
        onNodeWithText(replyContext).assertIsDisplayed()
        sendButton.assertIsEnabled().performClick()
        runOnIdle {
            assertEquals(listOf(typedText, typedText), submissions.map { it.body })
            assertTrue(editor.open)
            assertEquals(0, dismissals)
            submissions.last().onSuccess()
            sending = false
            assertFalse(editor.open)
            assertEquals("", editor.value.text)
        }
        field.assertDoesNotExist()
    }

    @Test
    fun tappingInputWhileEmojiPanelIsOpenReturnsToKeyboardMode() = runComposeUiTest {
        val editor = newEditor()
        editor.show(target)
        var emojiLabel = ""
        var keyboardLabel = ""
        val visibleKeyboardHeight = 120.dp
        var keyboardHeight by mutableStateOf(visibleKeyboardHeight)
        val keyboardInsets = object : WindowInsets by WindowInsets(bottom = 0.dp) {
            override fun getBottom(density: Density): Int = with(density) { keyboardHeight.roundToPx() }
        }

        setContent {
            MaterialTheme {
                val localizedEmojiLabel = stringResource(Res.string.ct_emoji)
                val localizedKeyboardLabel = stringResource(Res.string.ct_hide_emoji)
                SideEffect {
                    emojiLabel = localizedEmojiLabel
                    keyboardLabel = localizedKeyboardLabel
                }
                Box(Modifier.size(width = 320.dp, height = 400.dp)) {
                    PostQuickReply(
                        value = editor.value,
                        onValueChange = editor::edit,
                        sending = false,
                        onSend = {},
                        onExpand = {},
                        onDismiss = editor::dismiss,
                        modifier = Modifier.align(Alignment.BottomCenter),
                        replyContextLabel = replyContext,
                        keyboardInsets = keyboardInsets,
                    )
                }
            }
        }

        val field = onNodeWithTag(PostQuickReplyInputTag)
        runOnIdle {
            assertTrue(emojiLabel.isNotBlank())
            assertTrue(keyboardLabel.isNotBlank())
        }
        field.performTextInput(typedText)
        onNodeWithText(replyContext).assertIsDisplayed()
        val keyboardFieldTop = field.fetchSemanticsNode().boundsInRoot.top
        fun assertFieldPositionUnchanged() {
            assertEquals(keyboardFieldTop, field.fetchSemanticsNode().boundsInRoot.top, absoluteTolerance = 1f)
        }
        onNodeWithContentDescription(emojiLabel).performClick()
        onNodeWithContentDescription(keyboardLabel).assertIsDisplayed()
        assertFieldPositionUnchanged()
        runOnIdle { keyboardHeight = 0.dp }
        assertFieldPositionUnchanged()

        field.performTouchInput { click() }

        onNodeWithContentDescription(emojiLabel).assertIsDisplayed()
        onNodeWithContentDescription(keyboardLabel).assertDoesNotExist()
        assertFieldPositionUnchanged()
        runOnIdle { keyboardHeight = visibleKeyboardHeight / 2 }
        assertFieldPositionUnchanged()
        runOnIdle { keyboardHeight = visibleKeyboardHeight }
        assertFieldPositionUnchanged()
        onNodeWithText(replyContext).assertIsDisplayed()
        assertEquals(typedText, field.fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
        runOnIdle {
            assertEquals(target.id, editor.target?.id)
            assertEquals(typedText, editor.value.text)
        }
    }

    @Test
    fun anchoredEditorDrawsItsDraftAfterReopen() = assertReopenedEditorDrawsDraft(withAnchor = true)

    @Test
    fun editorWithoutAnchorDrawsItsDraftAfterReopen() = assertReopenedEditorDrawsDraft(withAnchor = false)

    private fun assertReopenedEditorDrawsDraft(withAnchor: Boolean) = runComposeUiTest {
        val editor = newEditor()
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(surfaceContainerHighest = Color.Blue),
            ) {
                Box(Modifier.size(width = 320.dp, height = 300.dp).background(Color.Red)) {
                    val anchor = if (withAnchor) {
                        with(LocalDensity.current) {
                            Rect(72.dp.toPx(), 256.dp.toPx(), 248.dp.toPx(), 292.dp.toPx())
                        }
                    } else null
                    PostQuickReplyOverlay(
                        open = editor.open,
                        anchor = anchor,
                        value = editor.value,
                        sending = false,
                        onValueChange = editor::edit,
                        onSend = {},
                        replyContextLabel = replyContext,
                        onClearReplyTarget = editor::clearTarget,
                        onDismiss = editor::dismiss,
                    )
                }
            }
        }

        val field = onNodeWithTag(PostQuickReplyInputTag)
        fun assertDraftDrawn() {
            onNodeWithText(replyContext).assertIsDisplayed()
            field.assertIsDisplayed()
            assertEquals(typedText, field.fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
            val fieldBounds = field.fetchSemanticsNode().boundsInRoot
            val pixels = onRoot().captureToImage().toPixelMap()
            val sample = pixels[fieldBounds.right.toInt() - 10, fieldBounds.bottom.toInt() - 10]
            assertTrue(sample.blue > 0.9f && sample.red < 0.15f && sample.green < 0.15f, "Expected blue editor fill, got $sample")
        }

        runOnIdle {
            editor.show(target)
            editor.edit(TextFieldValue(typedText))
        }
        mainClock.advanceTimeBy(400)
        waitForIdle()
        assertDraftDrawn()

        runOnIdle { editor.dismiss() }
        mainClock.advanceTimeBy(400)
        waitForIdle()
        onNodeWithText(replyContext).assertDoesNotExist()

        runOnIdle { editor.show() }
        mainClock.advanceTimeBy(400)
        waitForIdle()
        assertDraftDrawn()
    }

    private fun newEditor() = PostReplyEditor("account-a", postId, drafts = null, maxLength = 500)
}
