package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.lazy.LazyListState

/**
 * Call from the bottom collapse button, before removing the replies. As in Fluxdo, a floor
 * whose top is still visible reflows normally. Otherwise keep its successor at the old pixel
 * offset in the same remeasure that shrinks the floor, so later floors are not skipped.
 */
internal fun LazyListState.keepReplyTailOnCollapse(floorKey: String) {
    val layout = layoutInfo
    val floor = layout.visibleItemsInfo.firstOrNull { it.key == floorKey } ?: return
    if (floor.offset >= layout.viewportStartOffset) return

    val nextIndex = floor.index + 1
    if (nextIndex < layout.totalItemsCount) {
        val nextOffset = floor.offset + floor.size + layout.mainAxisItemSpacing
        requestScrollToItem(nextIndex, scrollOffset = -nextOffset)
    } else {
        requestScrollToItem(floor.index, scrollOffset = floor.size)
    }
}
