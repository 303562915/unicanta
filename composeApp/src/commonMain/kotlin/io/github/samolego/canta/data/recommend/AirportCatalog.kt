package io.github.samolego.canta.data.recommend

import io.github.samolego.canta.generated.resources.Res
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.round

/**
 * 机场价目目录：一个第三方导航站（华润赢）上按价格 / 流量 / 周期列出来的机场。
 *
 * 为什么单独一份、而不是塞进社区后端的 `airport_entries`：
 *
 *   * 那边是**用户贴的**条目（谁用着好、值得投一票），这边是**别人整理的价目**（谁多少钱、多少流量）。
 *     两件事的维护者不同，混在一张表里就会互相覆盖。
 *   * 这边不需要投票、不需要评论区，只需要能按价格和流量筛。
 *
 * 数据随包发（`files/airports_catalog.json`），不联网也能筛：站点本身被 Cloudflare 挡着，
 * 每次打开都去抓不现实，抓取脚本见 `tools/scrape-huarun-jichang.ps1`。
 *
 * **价格是站点标注的参考金额，不是本应用卖的价格**；最终以各家官网为准。
 */
@Serializable
data class CatalogAirport(
    val name: String = "",
    /** 站点上这一条的路径名，用来拼详情页地址。 */
    val slug: String = "",
    /** 套餐月流量，GB。0 表示站点没标。 */
    val trafficGb: Int = 0,
    /** 速度上限原文（`2000Mbps` / `不限速` / 空）。 */
    val speed: String = "",
    /** 设备数原文（`2 台` / `不限制` / 空）。 */
    val devices: String = "",
    /** 站点标注的参考付款金额，元。 */
    val price: Double = 0.0,
    /** `month` / `quarter` / `half` / `year` / `week` / `day` / `once` / `unknown`。 */
    val period: String = "unknown",
) {
    /** 站点上这一条的详情页。 */
    val url: String get() = "https://huarun.win/jichang/$slug"

    /** 周期怎么说：`月付` / `季付` / `按量`……认不出的写「价格未标」。 */
    val periodLabel: String
        get() = when (period) {
            "month" -> "月付"
            "quarter" -> "季付"
            "half" -> "半年付"
            "year" -> "年付"
            "week" -> "周付"
            "day" -> "日付"
            "once" -> "按量"
            else -> "未标周期"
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
    val priceLabel: String
        get() = cnyPerMonth?.let { "≈ ¥${money(it)} / 月" } ?: "¥${money(price)} · $periodLabel"

    /** 流量那一格；没标流量就不写。 */
    val trafficLabel: String
        get() = if (trafficGb <= 0) "" else "$trafficGb GB / 月"

    /** 列表里那一行副文字：价格 · 流量 · 速度 · 设备，空的不占位。 */
    val metaLine: String
        get() = listOfNotNull(
            priceLabel,
            trafficLabel.ifEmpty { null },
            speed.ifBlank { null },
            devices.ifBlank { null },
        ).joinToString(" · ")

    /** 图标方块里的字。 */
    val tileMark: String get() = name.trim().take(1).ifBlank { "?" }
}

/** 一整份目录（随包发的那一份）。 */
data class AirportCatalog(
    val entries: List<CatalogAirport> = emptyList(),
    /** 抓取时间，原文；页面用它说清"这是哪天的价"。 */
    val fetchedAt: String = "",
) {
    companion object {
        private const val RESOURCE_PATH = "files/airports_catalog.json"

        private val json = Json { ignoreUnknownKeys = true; isLenient = true }

        /**
         * 读随包发的那一份。读不到就给空目录——这一格是"参考价"，读不出来只是没法筛，
         * 不该让整页崩掉。
         */
        suspend fun bundled(): AirportCatalog = runCatching {
            val dto = json.decodeFromString<AirportCatalogDto>(
                Res.readBytes(RESOURCE_PATH).decodeToString(),
            )
            AirportCatalog(entries = dto.entries, fetchedAt = dto.fetchedAt)
        }.getOrDefault(AirportCatalog())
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
