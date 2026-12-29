package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class PostReplyScrollTest {
    @Test
    fun bottomCollapseKeepsTheNextFloorInPlace() = runComposeUiTest {
        val state = expandedThread(header = 320.dp, replies = 420.dp)
        val expanded = state.layoutInfo
        val nextOffset = expanded.viewportEndOffset * 3 / 4
        scrollToNestedReplyTail(state, nextOffset)
        assertEquals(nextOffset, state.itemOffset(NEXT))

        collapse()

        assertEquals(nextOffset, state.itemOffset(NEXT))
    }

    @Test
    fun bottomCollapseDoesNotPullAnOffscreenSuccessorIntoView() = runComposeUiTest {
        val state = expandedThread(header = 320.dp, replies = 420.dp)
        val realViewportEnd = state.layoutInfo.viewportEndOffset
        val nextOffset = realViewportEnd + 1
        scrollToNestedReplyTail(state, nextOffset)
        assertTrue(state.layoutInfo.visibleItemsInfo.none { it.key == NEXT })

        collapse()

        val layout = state.layoutInfo
        val floor = layout.visibleItemsInfo.first { it.key == FLOOR }
        assertEquals(nextOffset, floor.offset + floor.size + layout.mainAxisItemSpacing)
        assertTrue(layout.visibleItemsInfo.none { it.key == NEXT })
    }

    @Test
    fun floorWithVisibleTopReflowsNaturally() = runComposeUiTest {
        val state = expandedThread(header = 40.dp, replies = 40.dp)
        val floorBefore = state.itemOffset(FLOOR)
        val nextBefore = state.itemOffset(NEXT)
        assertTrue(floorBefore > 0)

        collapse()

        assertEquals(floorBefore, state.itemOffset(FLOOR))
        assertTrue(state.itemOffset(NEXT) < nextBefore)
    }

    @Test
    fun lastFloorRemainsAtTheEnd() = runComposeUiTest {
        val state = expandedThread(header = 320.dp, replies = 140.dp, floorBody = 320.dp, hasNext = false)
        val floorSize = state.layoutInfo.visibleItemsInfo.first { it.key == FLOOR }.size
        runOnIdle { state.requestScrollToItem(index = 1, scrollOffset = floorSize) }
        waitForIdle()
        assertTrue(state.itemOffset(FLOOR) < 0)

        collapse()

        assertFalse(state.canScrollForward)
    }

    private fun ComposeUiTest.expandedThread(
        header: Dp,
        replies: Dp,
        floorBody: Dp = 72.dp,
        hasNext: Boolean = true,
    ): LazyListState {
        val state = LazyListState(firstVisibleItemIndex = if (header > 240.dp) 1 else 0)
        var expanded by mutableStateOf(true)
        setContent {
            LazyColumn(
                modifier = Modifier.size(260.dp, 240.dp),
                state = state,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                item("thread-header") { Spacer(Modifier.height(header)) }
                item(FLOOR) {
                    Column {
                        Spacer(Modifier.height(floorBody))
                        if (expanded) {
                            Spacer(Modifier.height(replies))
                            Box(
                                Modifier.width(28.dp).height(28.dp).clickable {
                                    state.keepReplyTailOnCollapse(FLOOR)
                                    expanded = false
                                },
                            )
                        }
                    }
                }
                if (hasNext) item(NEXT) { Spacer(Modifier.height(420.dp)) }
            }
        }
        waitForIdle()
        return state
    }

    private fun ComposeUiTest.scrollToNestedReplyTail(state: LazyListState, nextOffset: Int) {
        val layout = state.layoutInfo
        val floor = layout.visibleItemsInfo.first { it.key == FLOOR }
        val scrollOffset = floor.size + layout.mainAxisItemSpacing - nextOffset
        runOnIdle { state.requestScrollToItem(floor.index, scrollOffset = scrollOffset) }
        waitForIdle()
        assertTrue(state.itemOffset(FLOOR) < 0)
    }

    private fun ComposeUiTest.collapse() {
        onNode(hasClickAction()).performClick()
        waitForIdle()
        assertTrue(onAllNodes(hasClickAction()).fetchSemanticsNodes().isEmpty())
    }

    private fun LazyListState.itemOffset(key: String): Int =
        layoutInfo.visibleItemsInfo.first { it.key == key }.offset

    private companion object {
        const val FLOOR = "c-50"
        const val NEXT = "c-51"
    }
}
