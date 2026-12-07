package io.github.samolego.canta.ui.component

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import io.github.samolego.canta.data.cache.ScreenCache
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable

/**
 * 「下次打开还停在原处」：把一屏滚到哪记在本地，回来时直接落到那一行。
 *
 * 为什么需要它：`rememberLazyListState` 只在**同一进程**里记住位置。App 被系统回收再打开、或者
 * 隔天冷启动，列表永远从头开始——用户说的「下次打开还在那」就是这件事。
 *
 * 记的是 [LazyListState.firstVisibleItemIndex] 与偏移，不是绝对像素：数据变了（少了几个包、
 * 多了几条帖）照样能落到大致那一行。
 *
 * 两件事必须一起做，少一件就会出难看的画面：
 *
 *  1. **落位要合法**（[guardIndex]）：数据比记忆的短时（包卸掉了、帖子删了），越界的 index 会让
 *     列表停在没有任何 item 的地方——看上去就是一整片空白，只有底栏浮在上面。
 *  2. **写入要有节流**：滚动时每帧都会产生新的位置，`conflate` + 一小段延迟把一串压成「停手之后
 *     的那一个」；停在顶部时干脆不写，省得每次进页面都覆盖一次。
 */
@Serializable
data class ScrollMemory(val index: Int = 0, val offset: Int = 0)

/** 停手多久算「就停在这」；比 [ScreenCache] 自己 800ms 的合并写入更短，避免滚完立刻退出时丢失。 */
private const val ScrollSaveDelayMillis = 500L

/** 一屏的滚动位置在 [ScreenCache] 里的键。各页面传自己的名字，别互相覆盖。 */
fun scrollCacheKey(page: String): String = "scroll:$page"

/**
 * 带记忆的列表滚动状态。
 *
 * 位置有三个来源，优先级从高到低：
 *
 *  1. **这一轮组合里手上那个实例** [live]：同一份组合还活着、而且真的被滚过，就以它为准；
 *  2. **记下来的那一行**（[ScreenCache]，`scroll:page`，内存里同步、盘上是兜底）：**每次重新组合都读**；
 *  3. 顶部（都没有）。
 *
 * 第 2 条是这一版改的关键。以前它被一道「这一轮运行里只读一次盘」的闸门挡着（`ScrollRestore.claim`），
 * 于是第一次进入页面时闸门放行、读到（往往是空的）那一份，之后从详情页返回、导航栈重建这一页时，
 * 闸门已经关了 —— 盘上明明记着「停在第二百行」，页面却从第一行开始。用户的话就是
 * 「看到底下了，返回，直接就得从最顶上开始」。
 *
 * 现在没有闸门：[ScreenCache.get] 先查内存（O(1)），查不到才反序列化盘上那份，重复读没有代价，
 * 而「返回时落在原处」是唯一要保证的事。
 *
 * @param page 这一屏的名字（`"apps"` / `"posts"` / `"messages"`…），落盘键由它生成。
 * @param restore 要不要读回上次那一行。默认读（返回时落回原处）；浏览型的目录页传 `false`
 *   ——那些页面要求"进来从第一个开始"，位置只在离开再回来时才有意义（见 [rememberOpenedFresh]）。
 *   只在**首次组合**取一次值，之后再变不会把已经落好的列表挪走。
 */
@Composable
fun rememberRememberedListState(page: String, restore: Boolean = true): LazyListState {
    val live = remember(page) { LazyListState() }
    val key = remember(page) { scrollCacheKey(page) }
    val saved = remember(key) { if (restore) ScreenCache.get<ScrollMemory>(key) else null }
    // 这一屏刚打开：旧位置作废。留着它，从详情页返回时又会被那条几天前的行号顶到中间
    // ——用户刚进来看到的是第一条，回去时却落在列表中间。
    LaunchedEffect(key, restore) { if (!restore) ScreenCache.remove(key) }
    // 盘上那份只管冷启动的第一次落位；手上那个只要真的被滚过，就以它为准（它永远是最新的）。
    val initial = live.position() ?: saved
    val state = rememberSavedListState(initial, live)
    guardIndex(initial, onCorrect = { last -> state.correctWhenIdle(last) }) {
        state.layoutInfo.totalItemsCount
    }
    LaunchedEffect(state, key) {
        snapshotFlow { ScrollMemory(state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset) }
            .distinctUntilChanged()
            .conflate()
            .collect { memory ->
                // 顶部不记：那是每次进来都会落到的地方，写它只是让上一次的位置白白丢掉。
                if (memory.index <= 0 && memory.offset <= 0) return@collect
                delay(ScrollSaveDelayMillis)
                ScreenCache.put(key, memory)
            }
    }
    return state
}

/** 网格版（应用列表那种自适应列）：同一套记忆，只是换成 [LazyGridState]。 */
@Composable
fun rememberRememberedGridState(page: String, restore: Boolean = true): LazyGridState {
    val live = remember(page) { LazyGridState() }
    val key = remember(page) { scrollCacheKey(page) }
    val saved = remember(key) { if (restore) ScreenCache.get<ScrollMemory>(key) else null }
    LaunchedEffect(key, restore) { if (!restore) ScreenCache.remove(key) }
    val initial = live.position() ?: saved
    val state = rememberSavedGridState(initial, live)
    guardIndex(initial, onCorrect = { last -> state.correctWhenIdle(last) }) {
        state.layoutInfo.totalItemsCount
    }
    LaunchedEffect(state, key) {
        snapshotFlow { ScrollMemory(state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset) }
            .distinctUntilChanged()
            .conflate()
            .collect { memory ->
                if (memory.index <= 0 && memory.offset <= 0) return@collect
                delay(ScrollSaveDelayMillis)
                ScreenCache.put(key, memory)
            }
    }
    return state
}

/**
 * 本进程里已经打开过的屏。进程重建（冷启动）自然清空——这正是要覆盖的那一种"刚打开"：
 * 系统的状态恢复会把 `rememberSaveable` 一起还回来，只看它分不清「重启后重新进来」与「从详情返回」。
 */
private val openedInThisProcess = mutableSetOf<String>()

/**
 * 这一屏是不是「刚打开的」：新进入它（设置页点进来、冷启动后第一次进来）为 `true`；
 * 从下一级页面返回、或在同一屏里重组为 `false`。
 *
 * 为什么要这个：浏览型的目录页（推荐、机场榜）要求"进来就从第一个开始"。但"新打开"和"从详情
 * 返回"在组合上长得一模一样——都是重新组合一次，`remember` 分不开，唯一的区别是 Navigation
 * 会把返回那一屏保存下来的状态还回来。`rememberSaveable` 正好只看这件差别：新 entry 从初值
 * （`false`）起，返回时拿到上一份（`true`）。
 *
 * 再加一层进程内名单，是因为系统恢复也会把 saveable 还回来：用户杀掉再点开 App、系统重建进程，
 * 那一屏照样是 `true`，于是"刚打开"又落回中间。进程级名单先问一句"这一屏本次运行出现过没有"。
 *
 * 读法固定是 `restore = !rememberOpenedFresh(page)`：新打开不读回记忆，返回才读。
 */
@Composable
fun rememberOpenedFresh(page: String): Boolean {
    val firstInProcess = remember(page) { openedInThisProcess.add(page) }
    var opened by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { opened = true }
    return firstInProcess || !opened
}

/**
 * 手上这个实例现在停在哪；已经在顶部就算「没有位置」——那是每次进来都会落到的地方，不值得为了让
 * 界面对着它而把盘上那份（上次真的停过的那一行）丢掉。
 *
 * 定义在这里是为了和 [rememberRememberedListState] 的文档贴在一起：它解释的是「回退到哪一份位置」，
 * 而不是列表本身。
 */
private fun LazyListState.position(): ScrollMemory? =
    if (firstVisibleItemIndex <= 0 && firstVisibleItemScrollOffset <= 0) {
        null
    } else {
        ScrollMemory(firstVisibleItemIndex, firstVisibleItemScrollOffset)
    }

private fun LazyGridState.position(): ScrollMemory? =
    if (firstVisibleItemIndex <= 0 && firstVisibleItemScrollOffset <= 0) {
        null
    } else {
        ScrollMemory(firstVisibleItemIndex, firstVisibleItemScrollOffset)
    }

/**
 * 列表状态：能落位就落位，落不了就从顶部来。
 *
 * `remember` 键用 [saved] 本身（不是它的字段）：一屏有多份列表（不同范围、不同 tab）时，换的那一份
 * 往往带同一个位置值，用值当键会把两份列表的状态混成一个。
 */
@Composable
private fun rememberSavedListState(saved: ScrollMemory?, live: LazyListState): LazyListState = remember(saved) {
    if (saved == null) {
        live
    } else {
        LazyListState(saved.index, saved.offset)
    }
}

@Composable
private fun rememberSavedGridState(saved: ScrollMemory?, live: LazyGridState): LazyGridState = remember(saved) {
    if (saved == null) {
        live
    } else {
        LazyGridState(saved.index, saved.offset)
    }
}

/**
 * 越界修正落位时**等手停下来**。
 *
 * 用户在拖、或者惯性还在滑的时候被程序化地改位置，那一串手势就被吃掉——现场表现正是
 * 「第一次划，划不动，只动一点点」。越界这一修只在"数据比记的短"时发生，晚到停手之后再修与立刻
 * 修没有任何可感差别。
 */
private suspend fun LazyListState.correctWhenIdle(lastIndex: Int) {
    snapshotFlow { isScrollInProgress }.first { !it }
    scrollToItem(lastIndex)
}

private suspend fun LazyGridState.correctWhenIdle(lastIndex: Int) {
    snapshotFlow { isScrollInProgress }.first { !it }
    scrollToItem(lastIndex)
}

/**
 * 越界修正：记忆里的位置比现在这份数据长时，落到最后一项。
 *
 * 不修的话表现是「从别的页面回来，整屏空白」——`LazyListState` 带着一个没有对应 item 的
 * [initialFirstVisibleItemIndex] 组合，在数据补齐之前不画任何东西，而包列表、帖子列表本来就
 * 会因为卸载/发帖/删帖变短。
 *
 * 等到列表真的测量出项数再判断（首帧 `totalItemsCount` 还是 0），否则会把「还没开始画」当成
 * 「数据是空的」。
 */
@Composable
private fun guardIndex(
    saved: ScrollMemory?,
    onCorrect: suspend (lastIndex: Int) -> Unit,
    totalItems: () -> Int,
) {
    val memory = saved ?: return
    LaunchedEffect(memory) {
        val total = snapshotFlow { totalItems() }.first { it > 0 }
        if (memory.index >= total) onCorrect(total - 1)
    }
}
