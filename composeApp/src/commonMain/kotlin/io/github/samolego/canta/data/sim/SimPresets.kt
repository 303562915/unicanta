package io.github.samolego.canta.data.sim

/**
 * SIM 卡国家码 / 运营商预设，照 [Nrfr](https://github.com/lmh-codes/Nrfr) 的
 * `CountryPresets` 与 `PresetCarriers` 原样搬过来（Apache-2.0）。
 *
 * 只放数据、不放界面：这些名字是专有名词（`中国香港`、`NTT docomo`），翻成英文只会比原文更难认，
 * 所以和原项目一样写死在代码里，不进 `strings.xml`。界面骨架（标题、按钮、提示）才是资源字符串。
 */

/** 一个可选的国家 / 地区：两位 ISO 码 + 给人看的名字。 */
data class SimCountry(val code: String, val name: String)

/**
 * 一个运营商预设。
 *
 * [name] 是下拉列表里显示的那一行，[english] 是真正写进 carrier config 的值——原项目就是这么做的：
 * 运营商名称覆盖那个键是给系统「显示」用的，英文名在各国 ROM 上都认，中文名反而会变成乱码方块。
 */
data class SimCarrierPreset(val name: String, val english: String, val region: String) {
    /** 列表最下面那一项「自定义」：没有地区、也没有要写的英文名。 */
    val isCustom: Boolean get() = region.isEmpty()
}

object SimPresets {

    /** 常用的国家与地区，按中文名排序（原项目也是这么排的）。 */
    val countries: List<SimCountry> = listOf(
        SimCountry("CN", "中国"),
        SimCountry("HK", "中国香港"),
        SimCountry("MO", "中国澳门"),
        SimCountry("TW", "中国台湾"),
        SimCountry("JP", "日本"),
        SimCountry("KR", "韩国"),
        SimCountry("US", "美国"),
        SimCountry("GB", "英国"),
        SimCountry("DE", "德国"),
        SimCountry("FR", "法国"),
        SimCountry("IT", "意大利"),
        SimCountry("ES", "西班牙"),
        SimCountry("PT", "葡萄牙"),
        SimCountry("RU", "俄罗斯"),
        SimCountry("IN", "印度"),
        SimCountry("AU", "澳大利亚"),
        SimCountry("NZ", "新西兰"),
        SimCountry("SG", "新加坡"),
        SimCountry("MY", "马来西亚"),
        SimCountry("TH", "泰国"),
        SimCountry("VN", "越南"),
        SimCountry("ID", "印度尼西亚"),
        SimCountry("PH", "菲律宾"),
        SimCountry("CA", "加拿大"),
        SimCountry("MX", "墨西哥"),
        SimCountry("BR", "巴西"),
        SimCountry("AR", "阿根廷"),
        SimCountry("ZA", "南非"),
    ).sortedBy { it.name }

    /** 「自定义」那一项在所有地区分组之后单独画，这里只放真实运营商。 */
    val carriers: List<SimCarrierPreset> = listOf(
        // 中国大陆
        SimCarrierPreset("中国移动", "China Mobile", "CN"),
        SimCarrierPreset("中国联通", "China Unicom", "CN"),
        SimCarrierPreset("中国电信", "China Telecom", "CN"),

        // 中国香港
        SimCarrierPreset("中国移动香港", "CMHK", "HK"),
        SimCarrierPreset("香港电讯", "HKT", "HK"),
        SimCarrierPreset("3香港", "3HK", "HK"),
        SimCarrierPreset("SmarTone", "SmarTone", "HK"),

        // 中国澳门
        SimCarrierPreset("澳门电讯", "CTM", "MO"),
        SimCarrierPreset("3澳门", "3 Macau", "MO"),

        // 中国台湾
        SimCarrierPreset("中华电信", "Chunghwa Telecom", "TW"),
        SimCarrierPreset("台湾大哥大", "Taiwan Mobile", "TW"),
        SimCarrierPreset("远传电信", "FarEasTone", "TW"),

        // 日本
        SimCarrierPreset("NTT docomo", "NTT docomo", "JP"),
        SimCarrierPreset("au", "au by KDDI", "JP"),
        SimCarrierPreset("Softbank", "Softbank", "JP"),
        SimCarrierPreset("Rakuten", "Rakuten Mobile", "JP"),

        // 韩国
        SimCarrierPreset("SK Telecom", "SK Telecom", "KR"),
        SimCarrierPreset("KT", "KT Corporation", "KR"),
        SimCarrierPreset("LG U+", "LG U+", "KR"),

        // 美国
        SimCarrierPreset("AT&T", "AT&T", "US"),
        SimCarrierPreset("T-Mobile", "T-Mobile USA", "US"),
        SimCarrierPreset("Verizon", "Verizon", "US"),
        SimCarrierPreset("Sprint", "Sprint", "US"),

        // 英国
        SimCarrierPreset("EE", "EE", "GB"),
        SimCarrierPreset("O2", "O2 UK", "GB"),
        SimCarrierPreset("Three", "Three UK", "GB"),
        SimCarrierPreset("Vodafone", "Vodafone UK", "GB"),

        // 新加坡
        SimCarrierPreset("Singtel", "Singtel", "SG"),
        SimCarrierPreset("StarHub", "StarHub", "SG"),
        SimCarrierPreset("M1", "M1", "SG"),

        // 马来西亚
        SimCarrierPreset("Maxis", "Maxis", "MY"),
        SimCarrierPreset("Celcom", "Celcom", "MY"),
        SimCarrierPreset("Digi", "Digi", "MY"),
        SimCarrierPreset("U Mobile", "U Mobile", "MY"),

        // 泰国
        SimCarrierPreset("AIS", "AIS", "TH"),
        SimCarrierPreset("DTAC", "DTAC", "TH"),
        SimCarrierPreset("True Move H", "True Move H", "TH"),

        // 越南
        SimCarrierPreset("Viettel", "Viettel Mobile", "VN"),
        SimCarrierPreset("Vinaphone", "Vinaphone", "VN"),
        SimCarrierPreset("Mobifone", "Mobifone", "VN"),

        // 印度尼西亚
        SimCarrierPreset("Telkomsel", "Telkomsel", "ID"),
        SimCarrierPreset("Indosat", "Indosat Ooredoo", "ID"),
        SimCarrierPreset("XL Axiata", "XL Axiata", "ID"),

        // 菲律宾
        SimCarrierPreset("Globe", "Globe Telecom", "PH"),
        SimCarrierPreset("Smart", "Smart Communications", "PH"),
        SimCarrierPreset("DITO", "DITO Telecommunity", "PH"),

        // 印度
        SimCarrierPreset("Jio", "Reliance Jio", "IN"),
        SimCarrierPreset("Airtel", "Bharti Airtel", "IN"),
        SimCarrierPreset("Vi", "Vodafone Idea", "IN"),

        // 澳大利亚
        SimCarrierPreset("Telstra", "Telstra", "AU"),
        SimCarrierPreset("Optus", "Optus", "AU"),
        SimCarrierPreset("Vodafone", "Vodafone AU", "AU"),

        // 加拿大
        SimCarrierPreset("Bell", "Bell Mobility", "CA"),
        SimCarrierPreset("Rogers", "Rogers Wireless", "CA"),
        SimCarrierPreset("Telus", "Telus Mobility", "CA"),

        // 德国
        SimCarrierPreset("Telekom", "T-Mobile DE", "DE"),
        SimCarrierPreset("Vodafone DE", "Vodafone DE", "DE"),
        SimCarrierPreset("O2 DE", "O2 DE", "DE"),

        // 法国
        SimCarrierPreset("Orange", "Orange FR", "FR"),
        SimCarrierPreset("SFR", "SFR", "FR"),
        SimCarrierPreset("Free", "Free Mobile", "FR"),
        SimCarrierPreset("Bouygues", "Bouygues Telecom", "FR"),

        // 意大利
        SimCarrierPreset("TIM", "Telecom Italia", "IT"),
        SimCarrierPreset("Vodafone IT", "Vodafone IT", "IT"),
        SimCarrierPreset("Wind Tre", "Wind Tre", "IT"),

        // 西班牙
        SimCarrierPreset("Movistar", "Movistar", "ES"),
        SimCarrierPreset("Vodafone ES", "Vodafone ES", "ES"),
        SimCarrierPreset("Orange ES", "Orange ES", "ES"),

        // 俄罗斯
        SimCarrierPreset("MTS", "MTS", "RU"),
        SimCarrierPreset("MegaFon", "MegaFon", "RU"),
        SimCarrierPreset("Beeline", "Beeline", "RU"),

        // 巴西
        SimCarrierPreset("Vivo", "Vivo", "BR"),
        SimCarrierPreset("Claro", "Claro", "BR"),
        SimCarrierPreset("TIM Brasil", "TIM Brasil", "BR"),
    )

    /** 下拉列表里「自定义」那一项；它不是真实运营商，所以不进 [carriers]。 */
    val customCarrier = SimCarrierPreset("自定义", "", "")

    /** 按地区分组，分组顺序就是 [carriers] 里第一次出现的顺序。 */
    fun carriersByRegion(): List<Pair<String, List<SimCarrierPreset>>> =
        carriers.groupBy { it.region }.map { (region, list) -> region to list }

    /** 地区码 → 中文名，下拉列表的分组标题用。 */
    fun regionName(region: String): String = countries.firstOrNull { it.code == region }?.name ?: region

    /** 国家码 → 中文名；认不出的（自定义的两位字母）原样返回。 */
    fun countryName(code: String?): String? = code?.takeIf { it.isNotBlank() }?.let { letter ->
        countries.firstOrNull { it.code.equals(letter, ignoreCase = true) }?.let { "${it.name} (${it.code})" }
            ?: letter.uppercase()
    }
}
