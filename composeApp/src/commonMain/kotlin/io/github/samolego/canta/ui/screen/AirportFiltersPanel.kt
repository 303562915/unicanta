package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * 机场排行上的筛选条件。
 *
 * 提在机场页（hub）持有，不放在榜单里：右上角那颗「筛选」按钮在顶栏，面板是底部弹出，
 * 榜单只负责按这份条件过滤。切到众筹再切回来，条件还在。
 *
 * @param period `all` 或 `month` / `quarter` / `half` / `year` / `once`。
 * @param bandIndex [AirportPriceBands] 的下标，0 是「不限」。
 * @param minTraffic 月流量下限（GB），0 = 不限。
 * @param sort `price`（月价低，默认——最便宜的排最前）/ `votes`（点赞多）/ `traffic`（流量多）/ `name`。
 */
data class AirportFilters(
    val period: String = "all",
    val bandIndex: Int = 0,
    val minTraffic: Int = 0,
    val sort: String = "price",
) {
    /** 有没有动过条件：右上角那颗按钮据此点一个小点。 */
    val active: Boolean
        get() = period != "all" || bandIndex != 0 || minTraffic != 0 || sort != "price"
}

/** 价格档：下标 0 是「不限」，其余是左闭右开区间。 */
data class AirportPriceBand(val label: String, val min: Double, val max: Double?)

/**
 * 一排标签：每颗标签就是一整套筛选条件（点一下顶替掉当前条件）。
 *
 * 用户要的是「按分类看」，不是自己一格一格调：所以标签只给常见的几种看法，
 * 细调仍然走右上角那颗按钮里的面板。**排序在面板里排第一组**。
 */
data class AirportCategory(
    val key: String,
    val label: String,
    val filters: AirportFilters,
)

val AirportCategories = listOf(
    AirportCategory("all", "全部", AirportFilters()),
    // 月价 ≤5 元：先按便宜的排。
    AirportCategory("cheap", "超便宜", AirportFilters(bandIndex = 1, sort = "price")),
    // 月流量 ≥1000G：先按流量多的排。
    AirportCategory("big", "大流量", AirportFilters(minTraffic = 1000, sort = "traffic")),
    // 年付：一次性付一年，折算下来通常最便宜。
    AirportCategory("yearly", "年付", AirportFilters(period = "year", sort = "price")),
    // 按量：买一包流量慢慢用。
    AirportCategory("once", "按量", AirportFilters(period = "once", sort = "price")),
)

/** 当前条件属于哪颗标签：不是整颗标签原样命中就落在「全部」上。 */
fun categoryOf(filters: AirportFilters): String =
    AirportCategories.firstOrNull { it.filters == filters }?.key ?: "all"

val AirportPriceBands = listOf(
    AirportPriceBand("不限", 0.0, null),
    AirportPriceBand("≤5", 0.0, 5.0),
    AirportPriceBand("5–10", 5.0, 10.0),
    AirportPriceBand("10–20", 10.0, 20.0),
)

/**
 * 筛选面板：从底下弹出来（与众筹详情同一套），一次把四组条件摆齐。
 *
 * 以前这四行直接钉在列表顶上，每一屏都被它们吃掉四行高度；现在收进面板里，列表回到"只看机场"。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AirportFiltersSheet(
    filters: AirportFilters,
    onChange: (AirportFilters) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "筛选",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { onChange(AirportFilters()) }) { Text("重置") }
                TextButton(onClick = onDismiss) { Text("完成") }
            }

            // 排序放第一组：用户挑机场时先决定"按什么排"，再决定"切掉哪些"。
            FilterGroup(label = "排序") {
                listOf(
                    "votes" to "点赞多",
                    "price" to "月价低",
                    "traffic" to "流量多",
                    "name" to "名字",
                ).forEach { (value, text) ->
                    FilterChip(text = text, selected = filters.sort == value) {
                        onChange(filters.copy(sort = value))
                    }
                }
            }

            FilterGroup(label = "周期") {
                listOf(
                    "all" to "全部",
                    "month" to "月付",
                    "quarter" to "季付",
                    "half" to "半年付",
                    "year" to "年付",
                    "once" to "按量",
                ).forEach { (value, text) ->
                    FilterChip(text = text, selected = filters.period == value) {
                        onChange(filters.copy(period = value))
                    }
                }
            }

            FilterGroup(label = "月价") {
                AirportPriceBands.forEachIndexed { index, band ->
                    FilterChip(text = band.label, selected = filters.bandIndex == index) {
                        onChange(filters.copy(bandIndex = index))
                    }
                }
            }

            FilterGroup(label = "月流量") {
                listOf(0 to "全部", 100 to "≥100G", 200 to "≥200G", 500 to "≥500G", 1000 to "≥1000G")
                    .forEach { (value, text) ->
                        FilterChip(text = text, selected = filters.minTraffic == value) {
                            onChange(filters.copy(minTraffic = value))
                        }
                    }
            }

            Spacer(Modifier.height(14.dp))
        }
    }
}

/** 一组条件：左边小标题，右边自动换行的一排胶囊（面板够宽，不横向滚）。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterGroup(label: String, content: @Composable () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 8.dp, top = 4.dp),
        )
        FlowRow(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            content()
        }
    }
}

/** 一个可点的筛选胶囊。 */
@Composable
private fun FilterChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        color = if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(if (selected) scheme.primary else scheme.surfaceContainerHigh)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

/** 一颗条件 chip 的数据：收起时排在那一行里，展开时铺进 FlowRow。 */
private class RailItem(val label: String, val selected: Boolean, val onClick: () -> Unit)

/**
 * 机场的条件条：与「应用推荐」页那一条**同一副样子**——平时一行（横滑），最前面一颗「展开」，
 * 点开铺成多行把全部条件一次看全，再点收起。
 *
 * 分类（超便宜 / 大流量 / 年付 / 按量）排在前面，后面接排序、月价、周期；都是同一个
 * `CategoryChip`，所以看起来就是一套筛子，而不是"两排各说各的"。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AirportFilterRail(
    filters: AirportFilters,
    onChange: (AirportFilters) -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val current = categoryOf(filters)
    val railItems = buildList {
        AirportCategories.forEach { category ->
            add(RailItem(category.label, current == category.key) { onChange(category.filters) })
        }
        listOf("price" to "月价低", "votes" to "点赞多", "traffic" to "流量多")
            .forEach { (value, text) ->
                add(RailItem(text, filters.sort == value) { onChange(filters.copy(sort = value)) })
            }
        AirportPriceBands.forEachIndexed { index, band ->
            add(RailItem(band.label, filters.bandIndex == index) { onChange(filters.copy(bandIndex = index)) })
        }
        listOf(
            "all" to "不限期",
            "month" to "月付",
            "quarter" to "季付",
            "half" to "半年付",
            "year" to "年付",
            "once" to "按量",
        ).forEach { (value, text) ->
            add(RailItem(text, filters.period == value) { onChange(filters.copy(period = value)) })
        }
    }

    if (expanded) {
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            CategoryToggle(expanded = true, onClick = { expanded = false })
            railItems.forEach { item ->
                CategoryChip(
                    label = item.label,
                    count = 0,
                    selected = item.selected,
                    onClick = item.onClick,
                )
            }
        }
    } else {
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            item(key = "toggle") {
                CategoryToggle(expanded = false, onClick = { expanded = true })
            }
            items(railItems.size) { index ->
                val item = railItems[index]
                CategoryChip(
                    label = item.label,
                    count = 0,
                    selected = item.selected,
                    onClick = item.onClick,
                )
            }
        }
    }
}
