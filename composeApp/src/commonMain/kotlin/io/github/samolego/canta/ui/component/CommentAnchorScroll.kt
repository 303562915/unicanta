package io.github.samolego.canta.ui.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import io.github.samolego.canta.data.community.CommentThread
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 「从我的评论 / 最近评论点进来，停在那一条上」的公共动作。
 *
 * 方案详情页（`PlanDetailScreen`）里那一套是手工写的；机场与推荐详情页的列表结构不同（评论段是
 * 最后一段、前面几块视数据出现或不出现），照抄 index 常数会错位，所以把「等列表就绪 → 算出锚点
 * 那一行的下标 → 滚过去 → 连闪两下」抽成这一个函数，两页共用。
 *
 * 前提：调用方已经把锚点线程排到评论段最前（`comments.threads().inOrder(order).withAnchorFirst(id)`）。
 * 于是落点 = 总 item 数 − 评论段之后的 item 数 − 线程数。
 *
 * [tailItems] 是评论段后面还有几个 item（这两页都是 0）；[expanded] / [onExpand] 用来把锚点线程
 * 的回复一起展开——折着的线程滚到了也只看到一行，等于没到。
 *
 * 返回当前闪光强度（0–1），直接交给 `commentThreads(highlight = ...)`。
 */
@Composable
fun rememberCommentAnchorHighlight(
    listState: LazyListState,
    threads: List<CommentThread>,
    anchorId: Long,
    tailItems: Int = 0,
    expanded: Set<Long> = emptySet(),
    onExpand: (Long) -> Unit = {},
): Float {
    var opened by remember(anchorId) { mutableStateOf(false) }
    var scrolled by remember(anchorId) { mutableStateOf(false) }
    var flashId by remember(anchorId) { mutableStateOf(0L) }
    val flash = remember(anchorId) { Animatable(0f) }

    LaunchedEffect(anchorId, threads) {
        if (anchorId <= 0L) return@LaunchedEffect
        // 评论还没到货时 threads 是空的：等在 key 里，到货那一次重跑。
        val anchored = threads.firstOrNull { it.comment.id == anchorId } ?: return@LaunchedEffect
        if (!opened) {
            opened = true
            if (anchored.replies.isNotEmpty() && anchored.comment.id !in expanded) {
                onExpand(anchored.comment.id)
            }
        }
        if (!scrolled) {
            // 首帧列表还没量过，`totalItemsCount` 是 0：等到它出现为止（最多等两秒，别把页面卡住）。
            val total = withTimeoutOrNull(2_000) {
                snapshotFlow { listState.layoutInfo.totalItemsCount }.first { it > 0 }
            } ?: 0
            if (total > 0) {
                scrolled = true
                val index = (total - tailItems - threads.size).coerceIn(0, total - 1)
                listState.scrollToItem(index)
                flashId = anchorId
            }
        }
    }

    // 闪光单独走一个 effect：滚动那个的 key 里有 threads，排序变化会让它重跑；闪到一半被取消的话，
    // 那一行会永远停在半亮。
    LaunchedEffect(flashId) {
        if (flashId == 0L) return@LaunchedEffect
        repeat(2) {
            flash.animateTo(0.9f, tween(170))
            flash.animateTo(0f, tween(240))
        }
        flashId = 0L
    }

    return flash.value
}
