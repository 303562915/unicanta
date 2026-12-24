package io.github.samolego.canta.ui.component

import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 滚动驱动的底部堆叠折叠（Bottom Stacked List Animation）。
 *
 * 列表项滑进视口底部那一段折叠带（底栏上方 [zone] 高）时，越靠近底栏压得越扁、越往上叠到
 * 上一项上；往上滑离开折叠带后又逐渐展开回原样。滑到列表尽头时整摞再完全展开（见下方
 * `relax`），最后一项不会被一直压着。
 *
 * 全部计算都写在 [graphicsLayer] 的绘制 lambda 里：读 [LazyListState.layoutInfo] 只让这一层
 * 重绘，滚动过程中不触发重组。只改绘制层，不改布局，点击区域与列表滚动都不受影响。
 *
 * 列表里**每一项**都要套上这个修饰符（包括标题、空态、页脚），否则下面那项算「上面压矮了多少」
 * 时会把没套的项也算进去，位移就对不上。`key` 用列表项在 `LazyColumn` 里声明的那个 key。
 *
 * @param listState 这一列列表自己的状态。
 * @param key 这一项在 `LazyColumn` 里的 key（`item(key = ...)` / `items(key = ...)` 的值）。
 * @param barRoom 底部悬浮栏占的高度：折叠带从它上面开始算（与列表 `contentPadding` 的底部留白一致）。
 * @param zone 折叠带的可见高度，越大折叠越早开始。
 * @param maxCompress 贴到最底部时纵向压扁的比例（0.2 = 压到 80%）。
 * @param maxOverlap 每一项叠到上一项上面的高度。
 */
@Composable
fun Modifier.bottomStackFold(
    listState: LazyListState,
    key: Any,
    barRoom: Dp = 96.dp,
    zone: Dp = 132.dp,
    maxCompress: Float = 0.2f,
    maxOverlap: Dp = 12.dp,
): Modifier {
    val density = LocalDensity.current
    val barRoomPx = with(density) { barRoom.toPx() }
    val zonePx = with(density) { zone.toPx() }
    val overlapPx = with(density) { maxOverlap.toPx() }
    return Modifier.graphicsLayer {
        val layout = listState.layoutInfo
        val self = layout.visibleItemsInfo.firstOrNull { it.key == key } ?: return@graphicsLayer
        // 折叠带的上沿：从列表视口底（LazyColumn 自己的高度）往上扣掉底栏和折叠带本身。
        val foldLine = layout.viewportSize.height - barRoomPx - zonePx

        // 最后一项已经露出来时，按「离滚动尽头还有多远」把整摞的折叠量收回去：
        // 滚到尽头正好完全展开，最后一项不会被永久压扁。离尽头越远（列表还没滚到底）折叠越完整；
        // 注意滚动时「已滚到底」时 remaining 为 0、再往回滚为负，所以取负号才是连续的变化，
        // 不能直接拿 remaining 正负分档（那会在最后一项刚进可视区时整摞突然弹开）。
        val lastVisible = layout.visibleItemsInfo.lastOrNull()
        val relax = if (lastVisible != null && lastVisible.index == layout.totalItemsCount - 1) {
            val remaining = (layout.viewportSize.height - layout.afterContentPadding) -
                (lastVisible.offset + lastVisible.size)
            (-remaining / zonePx).coerceIn(0f, 1f)
        } else {
            1f
        }
        if (relax <= 0f) {
            transformOrigin = TransformOrigin(0.5f, 0f)
            scaleX = 1f
            scaleY = 1f
            translationY = 0f
            alpha = 1f
            return@graphicsLayer
        }

        fun depthOf(item: LazyListItemInfo): Float =
            (((item.offset + item.size - foldLine) / zonePx).coerceIn(0f, 1f)) * relax

        val selfDepth = depthOf(self)
        // 折叠带里、排在这一项上面的每一项都变矮了；后面的项要往上挪同样的高度才不会留缝，
        // 再额外多挪 overlapPx，才能真的压到上一项上面。
        var shrinkAbove = 0f
        var stackedAbove = 0
        if (selfDepth > 0f) {
            for (other in layout.visibleItemsInfo) {
                if (other.index >= self.index) break
                val depth = depthOf(other)
                if (depth > 0f) {
                    shrinkAbove += other.size * maxCompress * depth
                    stackedAbove++
                }
            }
        }

        val scale = 1f - maxCompress * selfDepth
        transformOrigin = TransformOrigin(0.5f, 0f)
        scaleY = scale
        scaleX = 1f - maxCompress * 0.35f * selfDepth
        translationY = -(shrinkAbove + stackedAbove * overlapPx)
        alpha = 1f - 0.16f * selfDepth
    }
}
