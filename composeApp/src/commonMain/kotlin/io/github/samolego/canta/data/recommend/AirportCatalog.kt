package io.github.samolego.canta.data.recommend

import io.github.samolego.canta.data.AppBlobStorage
import io.github.samolego.canta.data.community.BED_AIRPORTS_URL
import io.github.samolego.canta.data.community.PAGES_AIRPORTS_URL
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.ct_discount
import io.github.samolego.canta.generated.resources.ct_per_month
import io.github.samolego.canta.generated.resources.ct_period_day
import io.github.samolego.canta.generated.resources.ct_period_half
import io.github.samolego.canta.generated.resources.ct_period_month
import io.github.samolego.canta.generated.resources.ct_period_once
import io.github.samolego.canta.generated.resources.ct_period_quarter
import io.github.samolego.canta.generated.resources.ct_period_unknown
import io.github.samolego.canta.generated.resources.ct_period_week
import io.github.samolego.canta.generated.resources.ct_period_year
import io.github.samolego.canta.generated.resources.ct_price_per_month
import io.github.samolego.canta.generated.resources.ct_price_period
import io.github.samolego.canta.generated.resources.ct_traffic
import io.github.samolego.canta.generated.resources.ct_until
import io.github.samolego.canta.util.LogUtils
import io.github.samolego.canta.util.currentTimeMillis
import io.github.samolego.canta.util.ioDispatcher
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.concurrent.Volatile
import kotlin.math.round
import androidx.compose.runtime.Composable
import org.jetbrains.compose.resources.stringResource

/**
 * 机场价目目录：按价格 / 流量 / 周期列出来的一份参考价目。
 *
 * 为什么单独一份、而不是塞进社区后端的 `airport_entries`：
 *
 *   * 那边是**用户贴的**条目（谁用着好、值得投一票），这边是**整理好的价目**（谁多少钱、多少流量）。
 *     两件事的维护者不同，混在一张表里就会互相覆盖。
 *   * 这边不需要投票、不需要评论区，只需要能按价格和流量筛。
 *
 * 数据随包发（`files/airports_catalog.json`），不联网也能筛。
 *
 * **这里只放"多少钱、多少流量"这类事实，不放任何外链**：不做导流。参数按名字并进机场列表与
 * 机场详情页（[io.github.samolego.canta.ui.screen.AirportRankTab]），不再单独一页；要看这家的官网，
 * 走社区里用户贴的那一条（`CommunityAirport.url`）。
 *
 * 价格是参考金额，不是本应用售卖的价格；最终以各家官网为准。第三方邀请码 / 推广参数一律不收录；
 * 本应用运营方自己的注册入口单独一格（[CatalogAirport.signupUrl]），只在详情页价目块里画一行入口。
 */
@Serializable
data class CatalogAirport(
    val name: String = "",
    /** 这一条在目录里的稳定标识：只当本地 key 与详情页路由参数用，不拼成任何网址。 */
    val slug: String = "",
    /** 套餐月流量，GB。0 表示没标。 */
    val trafficGb: Int = 0,
    /** 速度上限原文（`2000Mbps` / `不限速` / 空）。 */
    val speed: String = "",
    /** 设备数原文（`2 台` / `不限制` / 空）。 */
    val devices: String = "",
    /** 参考付款金额，元。 */
    val price: Double = 0.0,
    /** `month` / `quarter` / `half` / `year` / `week` / `day` / `once` / `unknown`。 */
    val period: String = "unknown",
    /**
     * 这一家的图标：`files/airport_icons/<slug>.png`（随包资源，`tools/make-airport-icons.py` 生成），
     * 或者图床直链（`http…`）。空串 = 没有图，界面退回名字首字的色块。
     */
    val icon: String = "",
    /**
     * 这一家现在有没有活动：每日抓取时从公告里摘出来的折扣与截止日。
     *
     * 没抓到就是 null —— 详情页那一块整块不画（不留"暂无活动"占位）。
     */
    val promo: CatalogPromo? = null,
    /**
     * 这一家的套餐明细：一档一行（名字、流量、速度、设备数、价格、周期）。
     *
     * 列表页只给"最低那一档"，详情页要回答"有几种、各多少钱"，所以把详情页那几档也带进来。
     * 空表 = 还没抓过这家，页面就只显示上面那几格。
     */
    val plans: List<CatalogPlan> = emptyList(),
    /**
     * 运营方自己的注册入口：带推荐码的完整链接，空串 = 没有。
     *
     * 目录不抓第三方邀请码；这一格是**本应用运营方**给自己目录里的机场放的注册入口，
     * 详情页「参考价目」里画一行可点的入口。旧版客户端不认识这个字段，忽略即可。
     */
    val signupUrl: String = "",
) {
    /** 周期怎么说：`月付` / `季付` / `按量`……认不出的写「价格未标」。 */
    @Composable
    fun periodText(): String = when (period) {
            "month" -> stringResource(Res.string.ct_period_month)
            "quarter" -> stringResource(Res.string.ct_period_quarter)
            "half" -> stringResource(Res.string.ct_period_half)
            "year" -> stringResource(Res.string.ct_period_year)
            "week" -> stringResource(Res.string.ct_period_week)
            "day" -> stringResource(Res.string.ct_period_day)
            "once" -> stringResource(Res.string.ct_period_once)
            else -> stringResource(Res.string.ct_period_unknown)
        }

    /**
     * 折算成每月多少钱，用来把不同周期放到同一把尺子上比。
     *
     * 按量、日付、周期不明的返回 null：那几种本来就不是"包月"，硬折算只会编出一个假数字。
     */
    val cnyPerMonth: Double?
        get() = when (period) {
            "month" -> price
            "quarter" -> price / 3
            "half" -> price / 6
            "year" -> price / 12
            "week" -> price * 52 / 12
            else -> null
        }

    /** 一行小字里价格那一格：能折月价就写月价，不能就写原文 + 周期。 */
    @Composable
    fun priceText(): String = cnyPerMonth?.let {
        stringResource(Res.string.ct_per_month, "¥${money(it)}")
    } ?: stringResource(Res.string.ct_price_period, "¥${money(price)}", periodText())

    /** 流量那一格；没标流量就不写。 */
    @Composable
    fun trafficText(): String =
        if (trafficGb <= 0) "" else stringResource(Res.string.ct_traffic, trafficGb)

    /** 列表里那一行副文字：价格 · 流量 · 速度 · 设备，空的不占位。 */
    @Composable
    fun metaText(): String = listOfNotNull(
        priceText(),
        trafficText().ifEmpty { null },
        speed.ifBlank { null },
        devices.ifBlank { null },
    ).joinToString(" · ")

    /** 图标方块里的字。 */
    val tileMark: String get() = name.trim().take(1).ifBlank { "?" }
}

/** 一家的当前活动：几折、截止到哪天、一句摘要。没有优惠码、没有任何外部网址。 */
@Serializable
data class CatalogPromo(
    /** 7 = 七折；null = 只写了"限时优惠"这种，没有具体折扣。 */
    val discount: Double? = null,
    /** 截止日，`2026-11-15` 这种原样文本；空串 = 没写。 */
    val until: String = "",
    /** 一句摘要，已经去掉链接与优惠码。 */
    val note: String = "",
) {
    /** 「7 折 · 截止 2026-11-15」。 */
    @Composable
    fun labelText(): String = listOfNotNull(
        discount?.let { stringResource(Res.string.ct_discount, money(it)) },
        until.ifBlank { null }?.let { stringResource(Res.string.ct_until, it) },
    ).joinToString(" · ")
}

/** 一档套餐：详情页里"有几种、各多少钱"那几行。 */@Serializable
data class CatalogPlan(
    val name: String = "",
    /** 月流量，GB；0 = 不限或没标（名字里一般写了"不限流量"）。 */
    val trafficGb: Int = 0,
    val speed: String = "",
    val devices: String = "",
    val price: Double = 0.0,
    /** `month` / `quarter` / `half` / `year` / `week` / `day` / `once` / `unknown`。 */
    val period: String = "unknown",
) {
    @Composable
    fun periodText(): String = when (period) {
        "month" -> stringResource(Res.string.ct_period_month)
        "quarter" -> stringResource(Res.string.ct_period_quarter)
        "half" -> stringResource(Res.string.ct_period_half)
        "year" -> stringResource(Res.string.ct_period_year)
        "week" -> stringResource(Res.string.ct_period_week)
        "day" -> stringResource(Res.string.ct_period_day)
        "once" -> stringResource(Res.string.ct_period_once)
        else -> ""
    }

    /** 折合月价；按量/日付没有月价。 */
    val cnyPerMonth: Double?
        get() = when (period) {
            "month" -> price
            "quarter" -> price / 3
            "half" -> price / 6
            "year" -> price / 12
            else -> null
        }

    /** 「¥128 年付 · ≈¥10.67/月」。 */
    @Composable
    fun priceText(): String {
        val base = stringResource(
            Res.string.ct_price_period,
            "¥${money(price)}",
            periodText().ifBlank { "" },
        ).trim()
        val perMonth = cnyPerMonth
        return if (perMonth != null && period != "month") {
            stringResource(Res.string.ct_price_per_month, base, "¥${money(perMonth)}")
        } else {
            base
        }
    }

    /** 一行摘要：`100GB · ¥2 月付`。 */
    @Composable
    fun lineText(): String = listOfNotNull(
        if (trafficGb > 0) "$trafficGb GB" else null,
        priceText(),
    ).joinToString(" · ")
}

/** 一整份目录（随包发的那一份 / 图床与 Pages 上的最新那份，两者同形）。 */data class AirportCatalog(
    val entries: List<CatalogAirport> = emptyList(),
    /** 抓取时间，原文；页面用它说清"这是哪天的价"。 */
    val fetchedAt: String = "",
) {
    companion object {
        private const val RESOURCE_PATH = "files/airports_catalog.json"

        private val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
            // 同步脚本历史上会给 promo.until 写 null；它是非空 String，不开启这一项时整份目录
            // 会直接解析失败（表现为机场页空列表 / 活动一直停在旧缓存）。null 按默认值 "" 处理。
            coerceInputValues = true
        }

        /**
         * 读随包发的那一份。读不到就给空目录——这一格是"参考价"，读不出来只是没法筛，
         * 不该让整页崩掉。
         *
         * 解析结果留在进程里（[bundledCache]）：这份编译时就固定，反复 `Res.readBytes` + 解码
         * 只是白花，而它正好在首帧那条路径上（见 [peek]）。
         */
        suspend fun bundled(): AirportCatalog {
            bundledCache?.let { return it }
            // 读文件 + 解码离开主线程：这一趟落在首屏之后，卡在主线程就是用户"第一下滑动只动一点点"
            // 的那一下（页面首帧空着，数据到了才开始画）。
            val loaded = withContext(Dispatchers.Default) {
                runCatching {
                    val dto = json.decodeFromString<AirportCatalogDto>(
                        Res.readBytes(RESOURCE_PATH).decodeToString(),
                    )
                    AirportCatalog(entries = dto.entries, fetchedAt = dto.fetchedAt)
                }.getOrDefault(AirportCatalog())
            }
            if (loaded.entries.isNotEmpty()) bundledCache = loaded
            return loaded
        }

        /**
         * 读**最新**的那一份：**盘上 → 随包**，网络只在后台补。
         *
         * 以前只读随包那份，于是「新机场 / 调价」要等下一次发版。现在 `airport-catalog-sync.yml`
         * 每天抓完把 `site/airports/catalog.json` 传一份进图床（`unicanta/db/airports.json`），
         * 客户端优先读它——国内直连，比 Pages 快；两个源都不通也还有随包那份，
         * 所以断网的人看到的仍是装机那天的价目，不是空白。
         *
         * 解析出空表（文件被写坏、或者抓到 0 家）也算没读到，接着试下一个源。
         */
        suspend fun load(): AirportCatalog {
            // 目录一天才变一次：读到就放 5 分钟，别每进一次列表 / 详情页都请求两遍。
            cached?.let { if (currentTimeMillis() - cachedAt < CACHE_TTL_MS) return it }
            // 0) 盘上那份：先给出去，界面立刻有价目可筛；网络那一趟在后台补，不让人对着空列表等。
            //    「下次先用缓存、再异步更新」就是这个意思——本次调用不等网络。
            diskCached()?.let { disk ->
                cached = disk
                _updates.value = disk
                // 磁盘那份**不算新鲜**（cachedAt 不动）：下一次进来还该再刷一次。
                refreshInBackground()
                LogUtils.i(LogUtils.ROUTE_TAG, "机场目录 · 磁盘缓存（${disk.entries.size} 家）→ 后台刷新中")
                return disk
            }
            // 1) 盘上还没有（第一次装 / 刚清过数据）：**先用随包那份**，网络放到后台。
            //    以前这里同步等网络——图床 8 秒、Pages 再 8 秒，首次进机场页就是一屏空白 +
            //    转圈，用户说的"卡"就是这一段。随包那份是几毫秒的本地读取。
            val bundledNow = bundled()
            if (bundledNow.entries.isNotEmpty()) {
                cached = bundledNow
                cachedAt = 0L
                _updates.value = bundledNow
                refreshInBackground()
                LogUtils.i(
                    LogUtils.ROUTE_TAG,
                    "机场目录 · 随包那份（${bundledNow.entries.size} 家）→ 后台刷新中",
                )
                return bundledNow
            }
            // 2) 连随包那份都没读到（打包坏了）：这时才值得同步等一次网络。
            return fetchOnline() ?: bundledNow
        }

        /** 网络那一趟：图床 → Pages；成功就写内存 + 落盘。返回 null = 两个源都没读到。 */
        private suspend fun fetchOnline(): AirportCatalog? {
            for ((url, route) in listOf(BED_AIRPORTS_URL to "图床", PAGES_AIRPORTS_URL to "Pages")) {
                if (url.isBlank()) continue
                // `runCatching` 会把 CancellationException 一起吞掉：切页面把这一趟取消，
                // 会被误记成「源不通」并打一条 WARNING。取消必须原样抛出去。
                val raw = try {
                    withTimeoutOrNull(ONLINE_TIMEOUT_MS) {
                        val response = onlineClient.get(url)
                        if (response.status.isSuccess()) response.bodyAsText() else null
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    null
                }
                val text = raw ?: continue
                val catalog = parse(text) ?: continue
                if (catalog.entries.isEmpty()) continue
                LogUtils.i(LogUtils.ROUTE_TAG, "机场目录 · $route（${catalog.entries.size} 家）")
                cached = catalog
                cachedAt = currentTimeMillis()
                _updates.value = catalog
                persist(catalog)
                return catalog
            }
            LogUtils.w(LogUtils.ROUTE_TAG, "机场目录 · 图床/Pages 都不通 → 随包内置")
            return null
        }

        /** `{"fetchedAt":…,"entries":[…]}` → 目录；写坏了就是 null（调用方接着试下一个源）。 */
        private fun parse(text: String): AirportCatalog? {
            val dto = runCatching {
                json.decodeFromString<AirportCatalogDto>(text)
            }.getOrNull() ?: return null
            return AirportCatalog(entries = dto.entries, fetchedAt = dto.fetchedAt)
        }

        /**
         * 盘上那份。存的是整份 JSON 原文，与网络那一份同形，所以解出来就是同一个对象。
         *
         * 读不出来（第一次运行 / 文件被清 / 旧格式）就当没有——这一层是加速，不是来源。
         */
        private fun diskCached(): AirportCatalog? {
            val bytes = runCatching { storage?.read() }.getOrNull() ?: return null
            if (bytes.isEmpty()) return null
            val text = runCatching { bytes.decodeToString() }.getOrNull() ?: return null
            return parse(text)?.takeIf { it.entries.isNotEmpty() }
        }

        /** 落盘；失败吞掉——缓存写不进去不该影响这一次读取。 */
        private suspend fun persist(catalog: AirportCatalog) {
            val sink = storage ?: return
            val text = runCatching {
                json.encodeToString(AirportCatalogDto(fetchedAt = catalog.fetchedAt, entries = catalog.entries))
            }.getOrNull() ?: return
            runCatching { sink.write(text.encodeToByteArray()) }
        }

        /**
         * 后台刷一次：已经有盘上那份在显示时调用。
         *
         * 单飞（[refreshing]）是有意的——列表页和详情页可能同时进来，没必要并发拉两遍同一份文件。
         * 失败只写日志：屏幕上已经有一份可用的价目了，刷不动就是晚点再刷。
         */
        private fun refreshInBackground() {
            if (refreshing) return
            refreshing = true
            scope.launch {
                try {
                    fetchOnline()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // 后台刷新失败不出声：下一次进入页面会再试。
                } finally {
                    refreshing = false
                }
            }
        }

        /**
         * 只取**手上已经有的**那一份：内存里的、或盘上的。同步返回，不联网、不算新鲜度。
         *
         * 给首帧用。以前列表页要等 `LaunchedEffect` 里那趟 `load()` 回来才有价目，于是第一帧
         * 榜单是空的（社区列表也还没到的时候就是一句"没有符合条件的"）。先用盘上那份把价目
         * 摆出来，网络那一趟照旧在后台换。
         */
        fun peek(): AirportCatalog? = cached ?: diskCached() ?: bundledCache

        /** 接上落盘。App 启动时调一次（见 `CantaAppDependencies`）；没接上时只剩内存与网络两层。 */
        fun bind(storage: AppBlobStorage) {
            this.storage = storage
            // 启动这一下同步读一次盘：首帧 `peek()` 直接命中内存，不用在组合里做 IO。
            if (cached == null) {
                cached = diskCached()
                cached?.let { _updates.value = it }
            }
            // 随包那份也在后台先解出来：第一次装、或者盘上还没有价目时，首帧 `peek()` 就有价目可画，
            // 不必先转一圈再把它读出来（见 `load` 的第 1 步）。
            scope.launch { runCatching { bundled() } }
        }

        /** [load] 读到的那份，放 [CACHE_TTL_MS]；失败不进缓存，下一次还试。 */
        private var cached: AirportCatalog? = null
        private var cachedAt: Long = 0L
        private const val CACHE_TTL_MS = 5 * 60_000L

        /**
         * 最近一次读到/刷新到的目录。
         *
         * [load] 在盘上/随包那份存在时会立刻返回旧数据、把网络请求放到后台；以前刷新成功后
         * 只改 [cached]，已经打开的详情页不会重画，活动就会一直停在旧的那条（用户看到的
         * 「还是老活动」）。网络刷新成功后推一次这个流，页面据此重新取当前条目即可。
         */
        private val _updates = MutableStateFlow<AirportCatalog?>(null)
        val updates: StateFlow<AirportCatalog?> = _updates.asStateFlow()

        /**
         * 随包那份（`files/airports_catalog.json`）解析好之后留在这里。
         *
         * 它是编译时就固定的一份，不需要每进一次页面就 `Res.readBytes` + 解码一次；更重要的是
         * 首帧 [peek] 要用它——盘上还没有价目时，这一份决定了页面是"立刻有价目"还是"先转圈"。
         */
        private var bundledCache: AirportCatalog? = null

        /** 落盘那一处；null = 还没接上（测试、或还没到启动那一行）。 */
        private var storage: AppBlobStorage? = null

        /** 后台刷新用的作用域：与调用方的生命周期无关，页面切走也让它跑完（结果进缓存）。 */
        private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)

        /** 后台刷新是否正在跑（单飞）。 */
        @Volatile
        private var refreshing = false

        /** 目录一天才变一次，读一次就够；不值得为它开长连接，也不该卡住整页。 */
        private const val ONLINE_TIMEOUT_MS = 8_000L

        /**
         * 只在 [load] 里用的客户端。
         *
         * 不复用社区仓储那个：价目表是纯只读静态文件，没登录、没 RPC，借来的那个 client
         * 还带着整套鉴权与超时配置。裸 `HttpClient()` 与 `DeviceHero` / `PostImage` 同一套写法。
         */
        private val onlineClient: HttpClient by lazy { HttpClient() }
    }
}

@Serializable
private data class AirportCatalogDto(
    val fetchedAt: String = "",
    val entries: List<CatalogAirport> = emptyList(),
)

/** 钱的写法：整数不带小数点，一位小数照写，两位才补零。Compose 里没有 `String.format`。 */
internal fun money(value: Double): String {
    val cents = round(value * 100).toLong()
    val whole = cents / 100
    val rest = (cents % 100).toInt()
    return when {
        rest == 0 -> whole.toString()
        rest % 10 == 0 -> "$whole.${rest / 10}"
        else -> "$whole.${rest.toString().padStart(2, '0')}"
    }
}

/**
 * 名字归一，用来把社区条目和价目条目对成同一条。
 *
 * 两边的写法常差一点点：`FlowerCloud 花云` 与 `FlowerCloud`、`一分机场` 与 `一分`、
 * `Kuromis 库洛米机场` 与 `Kuromis`。只按完全相同匹配会大面积对不上，详情页就看不到价格。
 *
 * 所以：小写、去掉空格与标点、**再去掉结尾那几个通用词**（机场 / VPN / 加速器 / 云 / 网络 /
 * 网络加速器 / telecom / network）——只用于匹配，显示的名字一个字都不改。
 */
private val AIRPORT_INVITE_URL = Regex("(?i)([?&#](code|aff|invite|invite_code)=|/i/|/r/)")

/** D1 管理端写回的邀请链接优先；裸官网地址才回退到价目目录的 signupUrl。 */
internal fun preferredAirportSignupUrl(entryUrl: String?, catalogSignupUrl: String?): String {
    val entry = entryUrl?.trim().orEmpty()
    val catalog = catalogSignupUrl?.trim().orEmpty()
    return when {
        entry.isNotEmpty() && AIRPORT_INVITE_URL.containsMatchIn(entry) -> entry
        catalog.isNotEmpty() -> catalog
        else -> entry
    }
}

internal fun normalizeAirportName(name: String): String {
    var text = name.lowercase()
        .replace(" ", "")
        .replace("\u3000", "")
        .replace("　", "")
        .replace("（", "")
        .replace("）", "")
        .replace("(", "")
        .replace(")", "")
    // 反复剥：有些名字是「XX 云机场」这种两层后缀。
    val suffixes = listOf(
        "网络加速器", "加速器", "机场", "vpn", "telecom", "network", "云",
    )
    var changed = true
    while (changed) {
        changed = false
        for (suffix in suffixes) {
            if (text.length > suffix.length && text.endsWith(suffix)) {
                text = text.removeSuffix(suffix)
                changed = true
            }
        }
    }
    return text
}
