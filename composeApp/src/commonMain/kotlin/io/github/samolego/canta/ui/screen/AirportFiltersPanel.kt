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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.listSaver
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
import io.github.samolego.canta.data.recommend.AirportTags
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.af_band_10_20
import io.github.samolego.canta.generated.resources.af_band_5_10
import io.github.samolego.canta.generated.resources.af_band_any
import io.github.samolego.canta.generated.resources.af_band_le5
import io.github.samolego.canta.generated.resources.af_cat_all
import io.github.samolego.canta.generated.resources.af_cat_big
import io.github.samolego.canta.generated.resources.af_cat_cheap
import io.github.samolego.canta.generated.resources.af_cat_once
import io.github.samolego.canta.generated.resources.af_cat_yearly
import io.github.samolego.canta.generated.resources.af_done
import io.github.samolego.canta.generated.resources.af_group_period
import io.github.samolego.canta.generated.resources.af_group_price
import io.github.samolego.canta.generated.resources.af_group_sort
import io.github.samolego.canta.generated.resources.af_group_tags
import io.github.samolego.canta.generated.resources.af_group_traffic
import io.github.samolego.canta.generated.resources.af_period_all
import io.github.samolego.canta.generated.resources.af_period_any
import io.github.samolego.canta.generated.resources.af_period_half
import io.github.samolego.canta.generated.resources.af_period_month
import io.github.samolego.canta.generated.resources.af_period_once
import io.github.samolego.canta.generated.resources.af_period_quarter
import io.github.samolego.canta.generated.resources.af_period_year
import io.github.samolego.canta.generated.resources.af_reset
import io.github.samolego.canta.generated.resources.af_sort_name
import io.github.samolego.canta.generated.resources.af_sort_price
import io.github.samolego.canta.generated.resources.af_sort_traffic
import io.github.samolego.canta.generated.resources.af_sort_votes
import io.github.samolego.canta.generated.resources.af_title
import io.github.samolego.canta.generated.resources.af_traffic_100
import io.github.samolego.canta.generated.resources.af_traffic_1000
import io.github.samolego.canta.generated.resources.af_traffic_200
import io.github.samolego.canta.generated.resources.af_traffic_500
import io.github.samolego.canta.generated.resources.af_traffic_all
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/**
 * 机场排行上的筛选条件。
 *
 * 提在机场页（hub）持有，不放在榜单里：右上角那颗「筛选」按钮在顶栏，面板是底部弹出，
 * 榜单只负责按这份条件过滤。切到众筹再切回来，条件还在。
 *
 * @param period `all` 或 `month` / `quarter` / `half` / `year` / `once`。
 * @param bandIndex [AirportPriceBands] 的下标，0 是「不限」。
 * @param minTraffic 月流量下限（GB），0 = 不限。
 * @param sort `votes`（点赞多，默认）/ `tag`（当前标签票多）/ `price`（月价低）/ `traffic`（流量多）/ `name`。
 * @param tag 标签排行（纯净度 / 性价比 / 便宜 / 速度快 / 备用 / 跑AI）；空串 = 不按标签排。
 */
data class AirportFilters(
    val period: String = "all",
    val bandIndex: Int = 0,
    val minTraffic: Int = 0,
    val sort: String = "votes",
    val tag: String = "",
) {
    /** 有没有动过条件：右上角那颗按钮据此点一个小点。 */
    val active: Boolean
        get() = period != "all" || bandIndex != 0 || minTraffic != 0 || sort != "votes" || tag.isNotEmpty()
}

/** 让筛选条件在配置重建后与面板显隐一起保留。 */
val AirportFiltersSaver = listSaver<AirportFilters, Any>(
    save = { listOf(it.period, it.bandIndex, it.minTraffic, it.sort, it.tag) },
    restore = {
        AirportFilters(
            period = it[0] as String,
            bandIndex = it[1] as Int,
            minTraffic = it[2] as Int,
            sort = it[3] as String,
            tag = it[4] as String,
        )
    },
)

/** 价格档：下标 0 是「不限」，其余是左闭右开区间。 */
data class AirportPriceBand(val labelRes: StringResource, val min: Double, val max: Double?)

/**
 * 一排标签：每颗标签就是一整套筛选条件（点一下顶替掉当前条件）。
 *
 * 用户要的是「按分类看」，不是自己一格一格调：所以标签只给常见的几种看法，
 * 细调仍然走右上角那颗按钮里的面板。**排序在面板里排第一组**。
 */
data class AirportCategory(
    val key: String,
    val labelRes: StringResource,
    val filters: AirportFilters,
)

val AirportTagCategories = AirportTags.map { tag ->
    AirportCategory("tag_${tag.key}", tag.labelRes, AirportFilters(tag = tag.key, sort = "tag"))
}

val AirportCategories = listOf(
    AirportCategory("all", Res.string.af_cat_all, AirportFilters()),
    // 月价 ≤5 元：先按便宜的排。
    AirportCategory("cheap", Res.string.af_cat_cheap, AirportFilters(bandIndex = 1, sort = "price")),
    // 月流量 ≥1000G：先按流量多的排。
    AirportCategory("big", Res.string.af_cat_big, AirportFilters(minTraffic = 1000, sort = "traffic")),
    // 年付：一次性付一年，折算下来通常最便宜。
    AirportCategory("yearly", Res.string.af_cat_yearly, AirportFilters(period = "year", sort = "price")),
    // 按量：买一包流量慢慢用。
    AirportCategory("once", Res.string.af_cat_once, AirportFilters(period = "once", sort = "price")),
) + AirportTagCategories

/** 顶上那一行只放常用：全部 / 标签榜 / 超便宜 / 大流量；年付、按量、月价低等细项收进筛选面板。 */
private val AirportRailCategories = listOf(
    AirportCategories.first { it.key == "all" },
) + AirportTagCategories + AirportCategories.filter { it.key == "cheap" || it.key == "big" }

/** 当前条件属于哪颗标签：不是整颗标签原样命中就落在「全部」上。 */
fun categoryOf(filters: AirportFilters): String =
    AirportCategories.firstOrNull { it.filters == filters }?.key ?: "all"

val AirportPriceBands = listOf(
    AirportPriceBand(Res.string.af_band_any, 0.0, null),
    AirportPriceBand(Res.string.af_band_le5, 0.0, 5.0),
    AirportPriceBand(Res.string.af_band_5_10, 5.0, 10.0),
    AirportPriceBand(Res.string.af_band_10_20, 10.0, 20.0),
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
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(Res.string.af_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { onChange(AirportFilters()) }) { Text(stringResource(Res.string.af_reset)) }
                TextButton(onClick = onDismiss) { Text(stringResource(Res.string.af_done)) }
            }

            // 排序放第一组：用户挑机场时先决定"按什么排"，再决定"切掉哪些"。
            FilterGroup(label = stringResource(Res.string.af_group_sort)) {
                listOf(
                    "votes" to Res.string.af_sort_votes,
                    "price" to Res.string.af_sort_price,
                    "traffic" to Res.string.af_sort_traffic,
                    "name" to Res.string.af_sort_name,
                ).forEach { (value, res) ->
                    FilterChip(text = stringResource(res), selected = filters.sort == value) {
                        onChange(filters.copy(sort = value, tag = if (value == "tag") filters.tag else ""))
                    }
                }
            }

            FilterGroup(label = stringResource(Res.string.af_group_tags)) {
                FilterChip(text = stringResource(Res.string.af_cat_all), selected = filters.tag.isEmpty()) {
                    onChange(filters.copy(tag = "", sort = if (filters.sort == "tag") "votes" else filters.sort))
                }
                AirportTags.forEach { tag ->
                    FilterChip(
                        text = stringResource(tag.labelRes),
                        selected = filters.tag == tag.key,
                    ) {
                        onChange(filters.copy(tag = tag.key, sort = "tag"))
                    }
                }
            }

            FilterGroup(label = stringResource(Res.string.af_group_period)) {
                listOf(
                    "all" to Res.string.af_period_all,
                    "month" to Res.string.af_period_month,
                    "quarter" to Res.string.af_period_quarter,
                    "half" to Res.string.af_period_half,
                    "year" to Res.string.af_period_year,
                    "once" to Res.string.af_period_once,
                ).forEach { (value, res) ->
                    FilterChip(text = stringResource(res), selected = filters.period == value) {
                        onChange(filters.copy(period = value))
                    }
                }
            }

            FilterGroup(label = stringResource(Res.string.af_group_price)) {
                AirportPriceBands.forEachIndexed { index, band ->
                    FilterChip(text = stringResource(band.labelRes), selected = filters.bandIndex == index) {
                        onChange(filters.copy(bandIndex = index))
                    }
                }
            }

            FilterGroup(label = stringResource(Res.string.af_group_traffic)) {
                listOf(
                    0 to Res.string.af_traffic_all,
                    100 to Res.string.af_traffic_100,
                    200 to Res.string.af_traffic_200,
                    500 to Res.string.af_traffic_500,
                    1000 to Res.string.af_traffic_1000,
                ).forEach { (value, res) ->
                        FilterChip(text = stringResource(res), selected = filters.minTraffic == value) {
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
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) scheme.primary else scheme.surfaceContainerHigh)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

/** 一颗条件 chip 的数据：收起时排在那一行里，展开时铺进 FlowRow。 */
private class RailItem(val label: String, val selected: Boolean, val onClick: () -> Unit)

/**
 * 机场的条件条：与「应用推荐」页那一条**同一副样子**——平时一行（横滑），右端钉一颗小圆箭头，
 * 点开铺成多行把全部条件一次看全（铺开时条件占满整行宽度，箭头跟到最后一块后面），再点收起。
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
        AirportRailCategories.forEach { category ->
            add(RailItem(stringResource(category.labelRes), current == category.key) { onChange(category.filters) })
        }
    }

    // 收起：一行横滑，箭头钉在右端；展开：条件铺满整行宽度，箭头跟在最后一块条件后面——
    // 不再给箭头留一整列（留了那一列，箭头底下就是一条空白，条件全被挤到左边）。
    val railPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 2.dp)
    if (expanded) {
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(railPadding),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            railItems.forEach { item ->
                CategoryChip(
                    label = item.label,
                    count = 0,
                    selected = item.selected,
                    onClick = item.onClick,
                )
            }
            CategoryToggle(expanded = true, onClick = { expanded = false })
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(railPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LazyRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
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
            Spacer(modifier = Modifier.width(6.dp))
            CategoryToggle(expanded = false, onClick = { expanded = true })
        }
    }
}
