package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.data.recommend.AirportCatalog
import io.github.samolego.canta.data.recommend.CatalogAirport
import io.github.samolego.canta.ui.fl.FlSurfaceLevel
import io.github.samolego.canta.ui.fl.colorOf

/**
 * 机场页的第四格「价目」：按价格、流量、付费周期筛一份随包发的机场目录。
 *
 * 数据来自第三方导航站（华润赢）的公开价目，抓取时存进
 * `files/airports_catalog.json`。**不联网也能筛**：站点本身被 Cloudflare 挡着，每次打开都去抓
 * 不现实；要更新就跑 `tools/scrape-huarun-jichang.ps1` 再发版。
 *
 * 与另外三格的分工：
 *
 *   * 推荐 / 投票：社区里**人**贴的机场，靠投票决定值不值得看；
 *   * 众筹：一群人合买同一家的订阅；
 *   * 价目（这一格）：**钱**的事——多少钱、多少流量、哪种周期最划算，点一条去站点看详情。
 */
@Composable
internal fun AirportPriceTab(
    platform: CantaPlatform,
    modifier: Modifier = Modifier,
) {
    var catalog by remember { mutableStateOf<AirportCatalog?>(null) }
    var loading by remember { mutableStateOf(true) }

    /** 选中的周期：`all` 或 `month` / `quarter` / `half` / `year` / `once`。 */
    var period by remember { mutableStateOf("all") }
    /** 选中的价格档；[PriceBands] 的下标，0 是「全部」。 */
    var bandIndex by remember { mutableStateOf(0) }
    /** 月流量下限，0 = 不限。 */
    var minTraffic by remember { mutableStateOf(0) }
    /** 排序：`price`（月价升）、`traffic`（流量降）、`name`。 */
    var sort by remember { mutableStateOf("price") }

    LaunchedEffect(Unit) {
        catalog = AirportCatalog.bundled()
        loading = false
    }

    val loaded = catalog
    if (loading || loaded == null) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val band = PriceBands[bandIndex.coerceIn(0, PriceBands.lastIndex)]
    val filtered = remember(loaded, period, bandIndex, minTraffic, sort) {
        loaded.entries
            .asSequence()
            .filter { entry -> period == "all" || entry.period == period }
            .filter { entry ->
                // 「全部」时不按价格筛；其余档位只筛得出月价的那几条——
                // 按量/日付本来就没有月价，硬塞进某一档等于编数字。
                if (band.max == null && band.min <= 0.0) {
                    true
                } else {
                    val perMonth = entry.cnyPerMonth ?: return@filter false
                    perMonth >= band.min && (band.max == null || perMonth < band.max)
                }
            }
            .filter { entry -> minTraffic <= 0 || entry.trafficGb >= minTraffic }
            .sortedWith(
                when (sort) {
                    "traffic" -> compareByDescending<CatalogAirport> { it.trafficGb }
                        .thenBy { it.name }
                    "name" -> compareBy { it.name }
                    else -> compareBy<CatalogAirport> { it.cnyPerMonth ?: Double.MAX_VALUE }
                        .thenBy { it.name }
                },
            )
            .toList()
    }

    Column(modifier = modifier.fillMaxSize()) {
        Text(
            text = "第三方导航站整理的价目（抓取于 ${loaded.fetchedAt.take(10)}）。" +
                "价格是那站的参考金额，以各家官网为准；点一条去那边看详情。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 2.dp),
        )

        FilterRow(label = "周期") {
            listOf(
                "all" to "全部",
                "month" to "月付",
                "quarter" to "季付",
                "half" to "半年付",
                "year" to "年付",
                "once" to "按量",
            ).forEach { (value, text) ->
                PriceChip(text = text, selected = period == value, onClick = { period = value })
            }
        }

        FilterRow(label = "月价") {
            PriceBands.forEachIndexed { index, priceBand ->
                PriceChip(
                    text = priceBand.label,
                    selected = bandIndex == index,
                    onClick = { bandIndex = index },
                )
            }
        }

        FilterRow(label = "月流量") {
            listOf(
                0 to "全部",
                100 to "≥100GB",
                200 to "≥200GB",
                500 to "≥500GB",
                1000 to "≥1000GB",
            ).forEach { (value, text) ->
                PriceChip(text = text, selected = minTraffic == value, onClick = { minTraffic = value })
            }
        }

        FilterRow(label = "排序") {
            listOf(
                "price" to "月价低到高",
                "traffic" to "流量多到少",
                "name" to "名字",
            ).forEach { (value, text) ->
                PriceChip(text = text, selected = sort == value, onClick = { sort = value })
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${filtered.size} 家",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "共 ${loaded.entries.size} 条目录",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (filtered.isEmpty()) {
            Text(
                text = "这几档没有对得上的。放宽一个条件再看。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 10.dp),
            )
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(bottom = 96.dp),
        ) {
            items(filtered, key = { "price-${it.slug}-${it.name}" }) { entry ->
                PriceRow(
                    entry = entry,
                    onClick = { if (entry.url.isNotBlank()) platform.openUrl(entry.url) },
                )
            }
        }
    }
}

/** 一组筛选条件：左边一个小标题，右边一排可横向滑动的 chip。 */
@Composable
private fun FilterRow(label: String, content: @Composable () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, end = 6.dp),
        )
        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(end = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            content()
        }
    }
}

/** 一个可点的筛选胶囊。 */
@Composable
private fun PriceChip(text: String, selected: Boolean, onClick: () -> Unit) {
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

/** 目录里的一行：图标、名字、价格 / 流量 / 速度 / 设备那一串，以及周期胶囊。 */
@Composable
private fun PriceRow(entry: CatalogAirport, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(scheme.surfaceContainerLow)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(AirportTileSize)
                .clip(RoundedCornerShape(10.dp))
                .background(scheme.primary.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = entry.tileMark,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = scheme.primary,
            )
        }
        Spacer(modifier = Modifier.width(9.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = entry.name,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = entry.periodLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSecondaryContainer,
                    modifier = Modifier
                        .clip(RoundedCornerShape(percent = 50))
                        .background(scheme.secondaryContainer)
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
            Text(
                text = entry.metaLine,
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = "详情",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = scheme.primary,
        )
    }
}

/** 价格档：下标 0 是「全部」，其余是左闭右开区间。 */
private data class PriceBand(val label: String, val min: Double, val max: Double?)

private val PriceBands = listOf(
    PriceBand("全部", 0.0, null),
    PriceBand("≤5", 0.0, 5.0),
    PriceBand("5–10", 5.0, 10.0),
    PriceBand("10–20", 10.0, 20.0),
    PriceBand("20–50", 20.0, 50.0),
    PriceBand("50–100", 50.0, 100.0),
    PriceBand("100–200", 100.0, 200.0),
    PriceBand("200+", 200.0, null),
)
