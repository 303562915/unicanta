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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.data.community.PlanRepository
import io.github.samolego.canta.data.recommend.AirportCatalog
import io.github.samolego.canta.data.recommend.CatalogAirport
import io.github.samolego.canta.data.recommend.CommunityAirport
import io.github.samolego.canta.ui.component.rememberRememberedListState
import io.github.samolego.canta.ui.fl.FlSurfaceLevel
import io.github.samolego.canta.ui.fl.colorOf
import io.github.samolego.canta.util.IdentitySetup
import kotlinx.coroutines.launch

/**
 * 机场页第一格「排行」：**所有**机场按点赞、价格、流量、周期排成一张榜。
 *
 * 这一格合并了原来两样东西：
 *
 *   * 「机场推荐 / 机场投票」——现在不再分候选池与已上架：**直接上**，认同一票就是点赞，
 *     票数只代表"多少人觉得这家值得看"，不设过线门槛，也不再把条目从一格搬到另一格。
 *   * 「价目」——价格 / 流量 / 速度 / 设备不再单独一页：按名字把两边合并进同一个 item，
 *     一条里既有票和星，也有多少钱多少流量；筛选条件就摆在列表上面。
 *
 * 所以这里只有一张列表：**社区条目 + 只出现在价目里的条目**，并集展示。点开只对社区条目有效
 * （那一页有投票、评论、订阅）；只在价目里的条目没有详情页，参数就在行里看。
 *
 * @param state 社区机场的跨页快照，由调用方持有（与机场详情页共用）。
 * @param onOpenAirport 点开一条社区机场：进 [AirportDetailScreen]。
 */
@Composable
internal fun AirportRankTab(
    repository: PlanRepository?,
    platform: CantaPlatform,
    author: String,
    authorId: String,
    state: AirportTabState,
    modifier: Modifier = Modifier,
    setupGate: IdentitySetup = IdentitySetup.UNSET,
    onOpenAirport: (CommunityAirport) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val who = remember(authorId, author) { authorId.ifEmpty { author } }
    val listState = rememberRememberedListState("airport-rank")

    var airports by remember(state) { mutableStateOf(state.airports) }
    var loading by remember(state) { mutableStateOf(state.loading) }
    var error by remember(state) { mutableStateOf(state.error) }
    var reloadKey by remember(state) { mutableIntStateOf(state.reloadKey) }
    /** 参考价目：随包发的那一份，读一次就够。 */
    var catalog by remember { mutableStateOf<AirportCatalog?>(null) }
    var votingId by remember { mutableStateOf(0L) }
    var composerOpen by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var composerError by remember { mutableStateOf<String?>(null) }

    /** 筛选取值。`all` = 不限。 */
    var period by remember { mutableStateOf("all") }
    var bandIndex by remember { mutableIntStateOf(0) }
    var minTraffic by remember { mutableIntStateOf(0) }
    /** `votes`（票多到少）/ `price`（月价低到高）/ `traffic`（流量多到少）/ `name`。 */
    var sort by remember { mutableStateOf("votes") }

    LaunchedEffect(Unit) { catalog = AirportCatalog.bundled() }

    // 每次拿到新的一屏就写回外层：切到众筹再切回来，列表不重新转圈。
    LaunchedEffect(airports, loading, error, reloadKey, state.reloadKey) {
        if (state.reloadKey > reloadKey) reloadKey = state.reloadKey
        state.airports = airports
        state.loading = loading
        state.error = error
        if (reloadKey > state.reloadKey) state.reloadKey = reloadKey
    }

    LaunchedEffect(repository, who, reloadKey) {
        val repo = repository
        if (repo == null) {
            loading = false
            return@LaunchedEffect
        }
        if (state.loadedKey == reloadKey) return@LaunchedEffect
        if (airports.isEmpty()) loading = true
        val fresh = repo.airports(who)
        if (fresh != null) {
            airports = fresh
            error = null
            // 只有真拿到才记「这一屏已经是最新的」：失败也写会把这一格钉死在空列表上。
            state.loadedKey = reloadKey
        } else {
            error = (repo.lastError ?: "机场列表没拉到，检查一下网络或代理。") + "（点右上角刷新再试）"
        }
        loading = false
    }

    val vote: (CommunityAirport, Boolean) -> Unit = vote@{ entry, agree ->
        val repo = repository
        if (repo == null) {
            platform.showMessage("社区后端没连上，点赞没发出去。")
            return@vote
        }
        if (votingId != 0L) return@vote
        votingId = entry.id
        scope.launch {
            val fresh = repo.voteAirport(entry.id, who, agree)
            votingId = 0L
            if (fresh == null) {
                platform.showMessage("没点上：${repo.lastError ?: "检查一下网络再试"}")
            } else {
                val updated = entry.copy(
                    agrees = fresh.agrees,
                    disagrees = fresh.disagrees,
                    mine = fresh.mine,
                    approved = fresh.approved,
                )
                airports = airports.map { if (it.id == updated.id) updated else it }
            }
        }
    }

    // 社区条目与价目条目按名字并起来：同名的一条里既有票，也有价。只在一边的照样出现。
    val merged = remember(airports, catalog) {
        val priced = catalog?.entries.orEmpty().groupBy { normalizeName(it.name) }
        val seen = mutableSetOf<String>()
        val rows = ArrayList<RankEntry>(airports.size + 8)
        airports.forEach { airport ->
            val key = normalizeName(airport.name)
            val price = priced[key]?.firstOrNull()
            if (price != null) seen += key
            rows += RankEntry(community = airport, catalog = price)
        }
        catalog?.entries.orEmpty().forEach { price ->
            if (normalizeName(price.name) !in seen) {
                rows += RankEntry(community = null, catalog = price)
            }
        }
        rows
    }

    val band = PriceBands[bandIndex.coerceIn(0, PriceBands.lastIndex)]
    val filtered = remember(merged, period, bandIndex, minTraffic, sort) {
        merged
            .asSequence()
            .filter { row ->
                period == "all" || row.catalog?.period == period
            }
            .filter { row ->
                // 「不限价格」不筛；其余档位要求这条有月价，且落在区间里。
                if (band.min <= 0.0 && band.max == null) {
                    true
                } else {
                    val perMonth = row.monthCny ?: return@filter false
                    perMonth >= band.min && (band.max == null || perMonth < band.max)
                }
            }
            .filter { row -> minTraffic <= 0 || (row.trafficGb ?: 0) >= minTraffic }
            .sortedWith(
                when (sort) {
                    "price" -> compareBy<RankEntry> { it.monthCny ?: Double.MAX_VALUE }
                        .thenByDescending { it.votes }
                    "traffic" -> compareByDescending<RankEntry> { it.trafficGb ?: 0 }
                        .thenByDescending { it.votes }
                    "name" -> compareBy { it.name.lowercase() }
                    else -> compareByDescending<RankEntry> { it.votes }
                        .thenBy { it.monthCny ?: Double.MAX_VALUE }
                },
            )
            .toList()
    }

    when {
        loading -> Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }

        else -> Column(modifier = modifier.fillMaxSize()) {
            Text(
                text = "所有机场都在这里，认同一票就是点赞；按价格 / 流量 / 周期筛。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 10.dp),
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
                    FilterChip(text = text, selected = period == value) { period = value }
                }
            }

            FilterRow(label = "月价") {
                PriceBands.forEachIndexed { index, priceBand ->
                    FilterChip(
                        text = priceBand.label,
                        selected = bandIndex == index,
                    ) { bandIndex = index }
                }
            }

            FilterRow(label = "月流量") {
                listOf(0 to "全部", 100 to "≥100G", 200 to "≥200G", 500 to "≥500G", 1000 to "≥1000G")
                    .forEach { (value, text) ->
                        FilterChip(text = text, selected = minTraffic == value) { minTraffic = value }
                    }
            }

            FilterRow(label = "排序") {
                listOf(
                    "votes" to "点赞多",
                    "price" to "月价低",
                    "traffic" to "流量多",
                    "name" to "名字",
                ).forEach { (value, text) ->
                    FilterChip(text = text, selected = sort == value) { sort = value }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 2.dp),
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
                    text = if (error != null) "没拉到社区列表" else "共 ${merged.size} 条",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (error != null) {
                Text(
                    text = error.orEmpty(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 2.dp),
                )
            }

            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                state = listState,
                contentPadding = PaddingValues(bottom = 96.dp),
            ) {
                item(key = "rank-share") {
                    ShareRow(
                        onClick = {
                            composerError = null
                            composerOpen = true
                        },
                    )
                }

                if (filtered.isEmpty()) {
                    item(key = "rank-empty") {
                        Text(
                            text = "这几档没有对得上的。放宽一个条件再看。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, top = 10.dp),
                        )
                    }
                }

                items(filtered, key = { "rank-${it.key}" }) { row ->
                    RankRow(
                        row = row,
                        voting = row.community != null && votingId == row.community.id,
                        canVote = who.isNotEmpty(),
                        onOpen = { row.community?.let(onOpenAirport) },
                        onVote = { agree -> row.community?.let { vote(it, agree) } },
                    )
                }
            }
        }
    }

    if (composerOpen) {
        AirportComposerDialog(
            submitting = busy,
            error = composerError,
            onDismiss = {
                composerOpen = false
                composerError = null
            },
            onSubmit = submit@{ name, kind, url, subscribeUrl, summary ->
                val repo = repository
                if (!setupGate.ready) {
                    composerError = setupGate.refusal
                    return@submit
                }
                if (repo == null) {
                    composerError = "社区后端没连上，提交没发出去。"
                    return@submit
                }
                scope.launch {
                    busy = true
                    composerError = null
                    val id = repo.addAirport(
                        name = name,
                        url = url,
                        subscribeUrl = subscribeUrl,
                        kind = kind,
                        summary = summary,
                        author = author,
                        authorId = who,
                    )
                    busy = false
                    if (id != null) {
                        composerOpen = false
                        reloadKey++
                        listState.scrollToItem(0)
                        platform.showMessage("已分享，等大家来点赞")
                    } else {
                        composerError = repo.lastError ?: "没发出去：检查一下网络再试"
                    }
                }
            },
            setupGate = setupGate,
        )
    }
}

/**
 * 一条排行：社区条目与价目条目合并后的样子。
 *
 * 两边各有一半信息：社区那边有票和星（人怎么想），价目那边有价格、流量、速度、设备（多少钱多少量）。
 * 一条里两样都摆，读的人不用在两个页面之间切。
 */
private data class RankEntry(val community: CommunityAirport?, val catalog: CatalogAirport?) {
    /** 列表 key：优先社区 id，其次价目的 slug/名字。 */
    val key: String
        get() = community?.let { "c${it.id}" } ?: "p${catalog?.slug ?: catalog?.name.orEmpty()}"

    val name: String
        get() = community?.name?.ifBlank { null } ?: catalog?.name ?: "未命名"

    /** 图标方块里的字。 */
    val tileMark: String get() = name.trim().take(1).ifBlank { "?" }

    /** 类型胶囊：社区那边说机场 / VPN / 自建；只有价目时写「价目」。 */
    val kindLabel: String get() = community?.kindLabel ?: "价目"

    val votes: Int get() = community?.votes ?: 0

    /** 社区那一行小字（星级、票数）；没有社区条目就是空串。 */
    val communityLine: String get() = community?.metaLine.orEmpty()

    /** 价目那一行小字（价格、流量、速度、设备）；没有价目条目就是空串。 */
    val priceLine: String get() = catalog?.metaLine.orEmpty()

    val monthCny: Double? get() = catalog?.cnyPerMonth
    val trafficGb: Int? get() = catalog?.trafficGb?.takeIf { it > 0 }
}

/** 名字归一：忽略大小写与空白，够把「Nexitally 奶昔」与「nexitally奶昔」当成同一条。 */
private fun normalizeName(name: String): String =
    name.lowercase().replace(" ", "").replace("\u3000", "").replace("　", "")

/** 列表最上面那一行：分享一个机场（与原来的入口同一副样子）。 */
@Composable
private fun ShareRow(onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 10.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(FlSurfaceLevel.Block.colorOf(scheme))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(scheme.primary),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = "+", color = scheme.onPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = "分享一个机场",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
            )
            Text(
                text = "贴官网和订阅就行；上架之后大家点赞，票数代表多少人说它值得看。",
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 排行里的一行：图标、名字、类型胶囊，两行小字（社区票数 / 价目参数），以及点赞。 */
@Composable
private fun RankRow(
    row: RankEntry,
    voting: Boolean,
    canVote: Boolean,
    onOpen: () -> Unit,
    onVote: (Boolean) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val community = row.community
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(scheme.surfaceContainerLow)
            .clickable(enabled = community != null, role = Role.Button, onClick = onOpen)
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
                text = row.tileMark,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = scheme.primary,
            )
        }
        Spacer(modifier = Modifier.width(9.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = row.name,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = row.kindLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSecondaryContainer,
                    modifier = Modifier
                        .clip(RoundedCornerShape(percent = 50))
                        .background(scheme.secondaryContainer)
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
            if (row.communityLine.isNotEmpty()) {
                Text(
                    text = row.communityLine,
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (row.priceLine.isNotEmpty()) {
                Text(
                    text = row.priceLine,
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.primary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (community == null) {
                Text(
                    text = "社区里还没有这家",
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
        Spacer(modifier = Modifier.width(6.dp))
        if (community != null) {
            // 点赞：认同一票就是赞，不认同单独一列。票数不代表"上不上架"，只代表多少人认为它值得看。
            CompactVote(
                label = "认同",
                count = community.agrees,
                selected = community.mine == true,
                color = AirportAgree,
                enabled = canVote && !voting,
                onClick = { onVote(true) },
            )
            Spacer(modifier = Modifier.width(4.dp))
            CompactVote(
                label = "不认同",
                count = community.disagrees,
                selected = community.mine == false,
                color = AirportDisagree,
                enabled = canVote && !voting,
                onClick = { onVote(false) },
            )
        } else {
            Text(
                text = "—",
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
            )
        }
    }
}

/** 一组筛选条件：左边小标题，右边一排可横向滑动的胶囊。 */
@Composable
private fun FilterRow(label: String, content: @Composable () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, end = 6.dp),
        )
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()).padding(end = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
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

/** 价格档：下标 0 是「不限」，其余是左闭右开区间。 */
private data class PriceBand(val label: String, val min: Double, val max: Double?)

private val PriceBands = listOf(
    PriceBand("不限", 0.0, null),
    PriceBand("≤5", 0.0, 5.0),
    PriceBand("5–10", 5.0, 10.0),
    PriceBand("10–20", 10.0, 20.0),
    PriceBand("20–50", 20.0, 50.0),
    PriceBand("50–100", 50.0, 100.0),
    PriceBand("100–200", 100.0, 200.0),
    PriceBand("200+", 200.0, null),
)
