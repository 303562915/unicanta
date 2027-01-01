package io.github.samolego.canta.ui.screen

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer

internal data class HaokaRow<T>(val key: String, val item: T)

// 同一商品可能跨页重复，或在历史中多次下架，不能用位置当作整张卡的身份。
internal fun <T> haokaRows(items: List<T>, keyOf: (T) -> String): List<HaokaRow<T>> {
    val seen = mutableMapOf<String, Int>()
    return items.map { item ->
        val key = keyOf(item)
        val occurrence = seen[key] ?: 0
        seen[key] = occurrence + 1
        HaokaRow("haoka:$occurrence:$key", item)
    }
}

/** 只在数据更换时驱动一次，滚动、图片加载和普通重组都不会重播。 */
internal class HaokaListMotion<T>(initial: List<HaokaRow<T>>) {
    var rows by mutableStateOf(initial)
        private set
    private var moving by mutableStateOf(emptyMap<String, Int>())
    private var leaving by mutableStateOf(false)
    private val visibility = Animatable(1f)

    suspend fun replace(next: List<HaokaRow<T>>, state: LazyListState) {
        if (next == rows) return
        val before = rows.mapTo(mutableSetOf()) { it.key }
        val after = next.mapTo(mutableSetOf()) { it.key }
        // 只有屏幕上确实消失的卡片才需要留在原位完成退场，翻页不等待。
        val outgoing = state.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? String }
            .filterTo(mutableSetOf()) { it in before && it !in after }
        try {
            if (outgoing.isNotEmpty()) {
                visibility.snapTo(1f)
                leaving = true
                moving = outgoing.associateWith { 0 }
                visibility.animateTo(0f, tween(155, easing = FastOutLinearInEasing))
            }
            val incoming = after - before
            if (incoming.isNotEmpty()) visibility.snapTo(0f)
            // 刷新时首项有稳定 key，LazyColumn 默认锚住旧首项，新增记录会被藏在屏幕上方。
            if (rows.isNotEmpty() && !state.canScrollBackward && rows.first().key != next.firstOrNull()?.key) {
                state.requestScrollToItem(0)
            }
            rows = next
            leaving = false
            // 只错开前几张的入场，共用一个进度，不为整页逐个启动计时器。
            moving = incoming.withIndex().associate { it.value to it.index.coerceAtMost(3) }
            if (incoming.isNotEmpty()) {
                visibility.animateTo(1f, spring(dampingRatio = 0.82f, stiffness = 440f))
            }
        } finally {
            moving = emptyMap()
            leaving = false
        }
    }

    fun departing(key: String) = leaving && key in moving

    fun layer(key: String, fromLeft: Boolean): Modifier {
        val rank = moving[key] ?: return Modifier
        val exit = leaving
        return Modifier.graphicsLayer {
            val shift = if (exit) 0f else rank * 0.055f
            val progress = ((visibility.value - shift) / (1f - shift)).coerceIn(0f, 1.04f)
            alpha = progress.coerceIn(0f, 1f)
            translationX = size.width * (1f - progress) * when {
                exit -> -0.42f
                fromLeft -> -0.18f
                else -> 0.18f
            }
            scaleX = 0.975f + 0.025f * progress
            scaleY = scaleX
        }
    }
}

@Composable
internal fun <T> rememberHaokaMotion(
    items: List<T>,
    state: LazyListState,
    keyOf: (T) -> String,
): HaokaListMotion<T> {
    val target = remember(items) { haokaRows(items, keyOf) }
    val motion = remember(state) { HaokaListMotion(target) }
    LaunchedEffect(motion, target) { motion.replace(target, state) }
    return motion
}

@Composable
internal fun LazyItemScope.HaokaMotionCard(
    motion: HaokaListMotion<*>,
    key: String,
    fromLeft: Boolean = false,
    content: @Composable () -> Unit,
) {
    Box(
        Modifier.animateItem(
            fadeInSpec = null,
            placementSpec = spring(dampingRatio = 0.88f, stiffness = 420f),
            fadeOutSpec = null,
        ).then(motion.layer(key, fromLeft)),
    ) { content() }
}
