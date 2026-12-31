package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import io.github.samolego.canta.data.recommend.AirportListCache
import io.github.samolego.canta.data.recommend.CatalogAirport
import io.github.samolego.canta.data.recommend.CommunityAirport
import io.github.samolego.canta.data.recommend.normalizeAirportName
import io.github.samolego.canta.ui.component.rememberOpenedFresh
import io.github.samolego.canta.ui.component.rememberRememberedListState
import io.github.samolego.canta.ui.fl.FlSurfaceLevel
import io.github.samolego.canta.ui.fl.colorOf
import io.github.samolego.canta.util.IdentitySetup
import io.github.samolego.canta.util.currentTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.ar_check_network
import io.github.samolego.canta.generated.resources.ar_down
import io.github.samolego.canta.generated.resources.ar_like_failed
import io.github.samolego.canta.generated.resources.ar_list_failed
import io.github.samolego.canta.generated.resources.ar_list_caption
import io.github.samolego.canta.generated.resources.ah_rank
import io.github.samolego.canta.generated.resources.ah_rank_n
import io.github.samolego.canta.generated.resources.ar_no_match
import io.github.samolego.canta.generated.resources.ar_no_search_match
import io.github.samolego.canta.generated.resources.ar_not_in_community
import io.github.samolego.canta.generated.resources.ar_offline_like
import io.github.samolego.canta.generated.resources.ar_offline_submit
import io.github.samolego.canta.generated.resources.ar_pull_retry
import io.github.samolego.canta.generated.resources.ar_share_hint
import io.github.samolego.canta.generated.resources.ar_saved_mark
import io.github.samolego.canta.generated.resources.ar_share_title
import io.github.samolego.canta.generated.resources.ar_shared
import io.github.samolego.canta.generated.resources.ar_submit_failed
import io.github.samolego.canta.generated.resources.ar_untitled
import io.github.samolego.canta.generated.resources.ar_up
import org.jetbrains.compose.resources.stringResource

/** 赞 / 踩各占一格，整组固定宽度；票数不改变这一列的边界。 */
private val AirportVoteSlotWidth = 50.dp
private val AirportVoteGap = 4.dp
private val AirportVoteGroupWidth = 104.dp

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
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AirportRankTab(
    repository: PlanRepository?,
    platform: CantaPlatform,
    author: String,
    authorId: String,
    state: AirportTabState,
    /** 机场页面导航实例的 id；新实例从榜首开始，详情返回沿用原列表位置。 */
    scrollResetKey: String = "",
    /** 筛选条件：由机场页持有（分类标签 + 右上角那颗按钮），榜单只负责按它过滤。 */
    filters: AirportFilters = AirportFilters(),
    /** 顶部搜索词：按机场名、套餐名和地区过滤合并后的榜单。 */
    query: String = "",
    /** 本机收藏的机场编号：已收藏的社区条目在名字前画一颗星。 */
    savedAirportIds: Set<Long> = emptySet(),
    /** 右下角那颗按钮：每加一次就把「分享一个机场」的弹层打开（0 = 不动）。 */
    openComposerTick: Int = 0,
    modifier: Modifier = Modifier,
    setupGate: IdentitySetup = IdentitySetup.UNSET,
    onOpenAirport: (CommunityAirport) -> Unit = {},
    /**
     * 身份读出来了没有（见 [AirportCrowdTab] 的同名参数）：首帧 `author` / `authorId` 还是空串，
     * 这时先不发请求，等它变成真值后这个 effect 自己会重启。
     */
    identityReady: Boolean = true,
) {
val txtListFailed = stringResource(Res.string.ar_list_failed)

val txtPullRetry = stringResource(Res.string.ar_pull_retry)

val txtOfflineLike = stringResource(Res.string.ar_offline_like)

val txtLikeFailed = stringResource(Res.string.ar_like_failed)

val txtCheckNetwork = stringResource(Res.string.ar_check_network)

val txtOfflineSubmit = stringResource(Res.string.ar_offline_submit)

val txtShared = stringResource(Res.string.ar_shared)

val txtSubmitFailed = stringResource(Res.string.ar_submit_failed)

val txtUntitled = stringResource(Res.string.ar_untitled)

    val scope = rememberCoroutineScope()
    val who = remember(authorId, author) { authorId.ifEmpty { author } }
    // 新打开这一屏（设置页点进来 / 冷启动后第一次进来）从榜上第一条开始；只有从机场详情返回时
    // 才落回原来那一行（辨别见 [rememberOpenedFresh]）。
    val scrollPage = "airport-rank:${scrollResetKey.ifEmpty { "default" }}"
    val listState = rememberRememberedListState(scrollPage, restore = !rememberOpenedFresh(scrollPage))

    /** 参考价目：先图床 / Pages 上的最新那份，读不到回随包那份（见 `AirportCatalog.load`）。 */
    // 首帧直接取手上那份（盘上的 / 上次读到的），别等 `LaunchedEffect` 里那趟网络：
    // 等它的话，社区列表也还没到的那一瞬，榜上一条都没有。
    var catalog by remember { mutableStateOf<AirportCatalog?>(AirportCatalog.peek()) }
    var airports by remember(state) {
        // 进程里那份通常在；进程被杀过 / 冷启动时它是空的，就取盘上那份（见 `AirportListCache`）。
        // 没有这一步，进来必然是空一屏 + 转圈，网络不顺时还要用户自己下拉刷新第二次。
        mutableStateOf(state.airports.ifEmpty { AirportListCache.read(who) })
    }
    // 手上一份东西都没有（社区列表与价目都是空的）就整屏转圈，别先画一屏"没有符合这些条件的"
    // 再换成列表。`state.loading` 不进这个判断：它一旦被上一次写成 false，首帧就会漏出空态。
    var loading by remember(state) {
        mutableStateOf(airports.isEmpty() && catalog == null)
    }
    var error by remember(state) { mutableStateOf(state.error) }
    var reloadKey by remember(state) { mutableIntStateOf(state.reloadKey) }
    var votingId by remember { mutableStateOf(0L) }
    var composerOpen by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var composerError by remember { mutableStateOf<String?>(null) }
    /** 下拉刷新的转圈：只由手势置位，拉完（无论成败）复位。 */
    var refreshing by remember { mutableStateOf(false) }

    // 右下角那颗按钮按下来：把弹层打开（计数递增，不是开关）。
    LaunchedEffect(openComposerTick) {
        if (openComposerTick > 0) {
            composerError = null
            composerOpen = true
        }
    }

    val catalogUpdates by AirportCatalog.updates.collectAsState()
    LaunchedEffect(catalogUpdates) { catalog = AirportCatalog.load() }

    // 每次拿到新的一屏就写回外层：切到众筹再切回来，列表不重新转圈。
    LaunchedEffect(airports, loading, error, reloadKey, state.reloadKey) {
        if (state.reloadKey > reloadKey) reloadKey = state.reloadKey
        state.airports = airports
        state.loading = loading
        state.error = error
        if (reloadKey > state.reloadKey) state.reloadKey = reloadKey
    }

    LaunchedEffect(repository, who, reloadKey, identityReady) {
        val repo = repository
        if (repo == null) {
            loading = false
            refreshing = false
            return@LaunchedEffect
        }
        // 身份还没读出来：这一趟先不发（见 `identityReady`）。它一变真值这个 effect 就会重启，
        // 以前那次重启会把第一趟请求取消掉，而取消被当成"没答上"，页面上就闪一句红字。
        if (!identityReady) {
            refreshing = false
            return@LaunchedEffect
        }
        // 每次进入排行都静默补一趟：列表先用本机缓存画，后台这一趟把最新的票数和
        // `mine`（我认同/不认同过哪条）刷新回来；不能因为 `loadedKey` 相等就跳过，
        // 否则换设备/清缓存后或服务端补上个人状态后，旧列表会一直不亮。
        if (airports.isEmpty()) loading = true
        // 这一趟重新拉：先把上一次留下的红字收起来。留着它，进页面第一眼看到的是
        // 「机场列表没拉到…（下拉再试）」，然后才换成列表——那正是"先说没有 / 没拉到、再显示"。
        error = null
        try {
            val fresh = repo.airports(who)
            if (fresh != null) {
            airports = fresh
            error = null
            // 只有真拿到才记「这一屏已经是最新的」：失败也写会把这一格钉死在空列表上。
            state.loadedKey = reloadKey
            // 记一下这一份是刚拉的：进页面那个 `refresh()` 靠它判断要不要再拉一趟（见 `AirportHubScreen`）。
            state.loadedAt = currentTimeMillis()
            // 顺手落盘：下一次冷启动 / 进程刚被杀之后，首帧就有这一份可画。
            AirportListCache.write(who, fresh)
        } else {
            error = (repo.lastError ?: txtListFailed) + txtPullRetry
            // 这一趟没拿到：把「已经是最新的」和「刚问过」一起归位。否则下一次进这一页会拿
            // 上一次成功的 `loadedKey` 提前返回，屏幕就一直停在空列表 + 这句红字上。
                state.loadedKey = -1
                state.loadedAt = 0L
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = (repo.lastError ?: e.message ?: txtListFailed) + txtPullRetry
            state.loadedKey = -1
            state.loadedAt = 0L
        } finally {
            loading = false
            refreshing = false
        }
    }

    val vote: (CommunityAirport, Boolean) -> Unit = vote@{ entry, agree ->
        val repo = repository
        if (repo == null) {
            platform.showMessage(txtOfflineLike)
            return@vote
        }
        if (votingId != 0L) return@vote
        votingId = entry.id
        scope.launch {
            val fresh = repo.voteAirport(entry.id, who, agree)
            votingId = 0L
            if (fresh == null) {
                platform.showMessage(txtLikeFailed.replace("%1\$s", repo.lastError ?: txtCheckNetwork))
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
            // 同名的社区条目只留第一条：库里同一个人可能把同一家分享两次（"魔戒" / "魔戒机场"），
            // 归一后是同一个 key，两条都会匹配到同一份价目，榜上就并排出现两行。
            if (key in seen) return@forEach
            val price = priced[key]?.firstOrNull()
            if (price != null) seen += key
            // 没有价目 = 既没价格也没套餐：榜上只剩一行名字，解决不了就不占位置。
            if (price != null) rows += RankEntry(community = airport, catalog = price)
        }
        catalog?.entries.orEmpty().forEach { price ->
            if (normalizeName(price.name) !in seen) {
                rows += RankEntry(community = null, catalog = price)
            }
        }
        rows
    }

    // 这个数就是 tab 标签上那个数：榜单算出来几条，标签写几条，两处不会对不上。
    LaunchedEffect(merged.size) { state.mergedCount = merged.size }

    val band = AirportPriceBands[filters.bandIndex.coerceIn(0, AirportPriceBands.lastIndex)]
    val filtered = remember(merged, filters, query) {
        merged
            .asSequence()
            .filter { row -> row.matchesSearch(query) }
            .filter { row ->
                filters.period == "all" || row.catalog?.period == filters.period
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
            .filter { row -> filters.minTraffic <= 0 || (row.trafficGb ?: 0) >= filters.minTraffic }
            .sortedWith(
                when (filters.sort) {
                    "price" -> compareBy<RankEntry> { it.monthCny ?: Double.MAX_VALUE }
                        .thenByDescending { it.agrees }
                    "traffic" -> compareByDescending<RankEntry> { it.trafficGb ?: 0 }
                        .thenByDescending { it.agrees }
                    "name" -> compareBy { it.name.lowercase() }
                    "tag" -> {
                        val tag = filters.tag
                        if (tag.isEmpty()) {
                            compareByDescending<RankEntry> { it.agrees }
                                .thenBy { it.monthCny ?: Double.MAX_VALUE }
                        } else {
                            compareByDescending<RankEntry> { it.tagVotes[tag] ?: 0 }
                                .thenByDescending { it.agrees }
                                .thenBy { it.monthCny ?: Double.MAX_VALUE }
                        }
                    }
                    else -> compareByDescending<RankEntry> { it.agrees }
                        .thenBy { it.monthCny ?: Double.MAX_VALUE }
                },
            )
            .toList()
    }

    when {
        loading -> Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }

        else -> PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                refreshing = true
                state.refresh()
            },
            modifier = modifier.fillMaxSize(),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // 筛选条件不在这里：它们收在顶栏「筛选」打开的底部面板里（见 AirportFiltersSheet），
                // 列表这一屏只放机场。
                if (error != null) {
                    Text(
                        text = error.orEmpty(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 6.dp),
                    )
                }

                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    state = listState,
                    contentPadding = PaddingValues(bottom = 96.dp),
                ) {
                    item(key = "rank-head") {
                        val scheme = MaterialTheme.colorScheme
                        val shape = RoundedCornerShape(20.dp)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 3.dp)
                                .clip(shape)
                                .background(scheme.primaryContainer.copy(alpha = 0.52f))
                                .border(1.dp, scheme.primary.copy(alpha = 0.15f), shape)
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = stringResource(Res.string.ah_rank),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = scheme.onPrimaryContainer,
                                )
                                Text(
                                    text = stringResource(Res.string.ar_list_caption),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = scheme.onPrimaryContainer.copy(alpha = 0.72f),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = stringResource(Res.string.ah_rank_n, filtered.size),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = scheme.onPrimaryContainer,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(percent = 50))
                                    .background(scheme.surface.copy(alpha = 0.62f))
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                    }
                    // 「没有符合条件的」只在两种情况下才是真的：数据已经在手上但被筛空了，
                    // 或者这一次没拉到（那种情况上面那行红字已经说清原因，不必再补一句）。
                    // 数据还在路上时不能这么说——用户第一眼应当看到"还在拉"，而不是一个结论。
                    if (filtered.isEmpty() && error == null) {
                        val waiting = airports.isEmpty() && catalog == null
                        item(key = if (waiting) "rank-waiting" else "rank-empty") {
                            if (waiting) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                    )
                                }
                            } else {
                                Text(
                                    text = stringResource(
                                        if (query.isNotBlank()) Res.string.ar_no_search_match else Res.string.ar_no_match
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.fillMaxWidth()
                                        .padding(start = 16.dp, end = 16.dp, top = 10.dp),
                                )
                            }
                        }
                    }

                    items(filtered, key = { "rank-${it.key}" }) { row ->
                        RankRow(
                            row = row,
                            voting = row.community != null && votingId == row.community.id,
                            canVote = who.isNotEmpty(),
                            saved = row.community?.id?.let { it in savedAirportIds } == true,
                            onOpen = { row.community?.let(onOpenAirport) },
                            onVote = { agree -> row.community?.let { vote(it, agree) } },
                        )
                    }
                }
            }
        }
    }

    if (composerOpen) {
        // 分享也是从底下弹（与详情、筛选、发起众筹同一套）。
        ModalBottomSheet(
            onDismissRequest = {
                if (!busy) {
                    composerOpen = false
                    composerError = null
                }
            },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false),
        ) {
            AirportComposerSheet(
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
                        composerError = txtOfflineSubmit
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
                            platform.showMessage(txtShared)
                        } else {
                            composerError = repo.lastError ?: txtSubmitFailed
                        }
                    }
                },
                setupGate = setupGate,
            )
        }
    }
}

/**
 * 一条排行：社区条目与价目条目合并后的样子。
 *
 * 两边各有一半信息：社区那边有票和星（人怎么想），价目那边有价格、流量、速度、设备（多少钱多少量）。
 * 一条里两样都摆，读的人不用在两个页面之间切。
 */
private data class RankEntry(val community: CommunityAirport?, val catalog: CatalogAirport?) {
    /** 搜索词按空格拆成若干个词，每个词都要能在机场名、套餐名、摘要或 slug 里命中。 */
    fun matchesSearch(raw: String): Boolean {
        val terms = raw.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (terms.isEmpty()) return true
        val haystack = buildString {
            append(name)
            append('\n')
            community?.name?.let { append(it); append('\n') }
            community?.summary?.let { append(it); append('\n') }
            catalog?.name?.let { append(it); append('\n') }
            catalog?.slug?.let { append(it); append('\n') }
            catalog?.plans?.forEach { append(it.name); append('\n') }
        }.lowercase()
        return terms.all { haystack.contains(it) }
    }

    /** 列表 key：优先社区 id，其次价目的 slug/名字。 */
    val key: String
        get() = community?.let { "c${it.id}" } ?: "p${catalog?.slug ?: catalog?.name.orEmpty()}"

    val name: String
        get() = community?.name?.ifBlank { null } ?: catalog?.name.orEmpty()

    /** 图标方块里的字。 */
    val tileMark: String get() = name.trim().take(1).ifBlank { "?" }

    /** 类型胶囊：社区那边说机场 / VPN / 自建；只有价目时写「价目」。 */
    /** 「机场」不再单独标（目录里只有这一类）；自建这种少数派才画一枚小标。 */
    val kindLabel: String? get() = community?.kindLabel?.takeIf { it != "机场" }

    /** 点赞数（只算认同票）：排序用这个，不把踩的票加进来。 */
    val agrees: Int get() = community?.agrees ?: 0
    val tagVotes: Map<String, Int> get() = community?.tagVotes.orEmpty()

    /** 社区那一行小字（星级、票数）；没有社区条目就是空串。 */
    val communityLine: String get() = community?.metaLine.orEmpty()

    /** 价目那一行小字（价格、流量、速度、设备）；没有价目条目就是空串。 */
    @Composable
    fun priceLineText(): String = catalog?.metaText().orEmpty()

    /** 图标：价目那边带的 `files/airport_icons/<slug>.png`；没有就是 null，格子退回首字色块。 */
    val iconPath: String? get() = catalog?.icon?.ifBlank { null }

    val monthCny: Double? get() = catalog?.cnyPerMonth
    val trafficGb: Int? get() = catalog?.trafficGb?.takeIf { it > 0 }
}

/** 名字归一：与详情页共用一套规则（见 `normalizeAirportName`），两边才对得上同一条。 */
private fun normalizeName(name: String): String = normalizeAirportName(name)

/** 列表最上面那一行：分享一个机场（与原来的入口同一副样子）。 */
@Composable
private fun ShareRow(onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 10.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(FlSurfaceLevel.Card.colorOf(scheme))
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 11.dp),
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
                text = stringResource(Res.string.ar_share_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
            )
            Text(
                text = stringResource(Res.string.ar_share_hint),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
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
    saved: Boolean,
    onOpen: () -> Unit,
    onVote: (Boolean) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val community = row.community
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 6.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(scheme.surfaceContainerLow)
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.28f), RoundedCornerShape(16.dp))
            .clickable(enabled = community != null, role = Role.Button, onClick = onOpen)
            .padding(horizontal = 11.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.size(AirportTileSize),
        ) {
            AppTile(
                mark = row.tileMark,
                accent = scheme.primary,
                size = AirportTileSize,
                corner = 10.dp,
                icon = row.iconPath,
            )
        }
        Spacer(modifier = Modifier.width(9.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // 收藏过的机场在名字前画一颗实心星：榜单本身不提供收藏入口，这个标只负责认出来。
                if (saved) {
                    Icon(
                        imageVector = Icons.Rounded.Star,
                        contentDescription = stringResource(Res.string.ar_saved_mark),
                        tint = scheme.primary,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                }
                Text(
                    text = row.name.ifBlank { stringResource(Res.string.ar_untitled) },
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(modifier = Modifier.width(5.dp))
                // 「机场」这一枚不标了：目录里现在只有机场，人人都挂一枚等于没信息。
                // 自建那种少数派才值得占一格。
                row.kindLabel?.let { label ->
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSecondaryContainer,
                        modifier = Modifier
                            .clip(RoundedCornerShape(percent = 50))
                            .background(scheme.secondaryContainer)
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                }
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
            val priceLine = row.priceLineText()
            if (priceLine.isNotEmpty()) {
                Text(
                    text = priceLine,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = scheme.onSecondaryContainer,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(scheme.secondaryContainer.copy(alpha = 0.56f))
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                )
            }
            if (community == null) {
                Text(
                    text = stringResource(Res.string.ar_not_in_community),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
        Spacer(modifier = Modifier.width(6.dp))
        // 赞 / 踩固定占两格：数字位数和有没有票都不改变外边距，所有行的图标与数字才会竖着对齐。
        Box(
            modifier = Modifier.width(AirportVoteGroupWidth),
            contentAlignment = Alignment.CenterEnd,
        ) {
            if (community != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(AirportVoteGap)) {
                    // 点赞：认同一票就是赞，不认同单独一列。票数不代表"上不上架"，只代表多少人认为它值得看。
                    AirportVote(
                        up = true,
                        count = community.agrees,
                        selected = community.mine == true,
                        color = AirportAgree,
                        enabled = canVote && !voting,
                        onClick = { onVote(true) },
                    )
                    AirportVote(
                        up = false,
                        count = community.disagrees,
                        selected = community.mine == false,
                        color = AirportDisagree,
                        enabled = canVote && !voting,
                        onClick = { onVote(false) },
                    )
                }
            } else {
                Text(
                    text = "—",
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * 机场那一列的赞 / 踩：**实心拇指图标 + 数字**（点赞、倒点赞）。
 *
 * 不复用推荐页的 `CompactVote`：那边是"✓ + 文字"的旧样子，而且它所在的文件此刻正被别的会话
 * 改动，共用会把两边的编译问题捆在一起。这里只画机场需要的那一种。
 */
@Composable
private fun AirportVote(
    up: Boolean,
    count: Int,
    selected: Boolean,
    color: Color,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .width(AirportVoteSlotWidth)
            .clip(RoundedCornerShape(percent = 50))
            .background(if (selected) color else FlSurfaceLevel.Page.raised.colorOf(scheme))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 5.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = if (up) Icons.Filled.ThumbUp else Icons.Filled.ThumbDown,
            contentDescription = stringResource(if (up) Res.string.ar_up else Res.string.ar_down),
            tint = if (selected) Color.White else scheme.onSurface,
            modifier = Modifier.size(13.dp),
        )
        if (count > 0) {
            Spacer(modifier = Modifier.width(3.dp))
            Text(
                text = count.toString(),
                fontSize = 11.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) Color.White else scheme.onSurface,
                maxLines = 1,
            )
        }
    }
}