package io.github.samolego.canta.data.sim

/** Nrfr v1.5.7 preset catalog (Apache-2.0). */
object CountryPresets {
    data class CountryInfo(val code: String, val name: String)
    private val priorityCodes = listOf("CN", "HK", "MO", "TW")
    private val allCountries = listOf(
        CountryInfo("CN", "中国"), CountryInfo("HK", "中国香港"), CountryInfo("MO", "中国澳门"), CountryInfo("TW", "中国台湾"),
        CountryInfo("JP", "日本"), CountryInfo("KR", "韩国"), CountryInfo("US", "美国"), CountryInfo("GB", "英国"),
        CountryInfo("DE", "德国"), CountryInfo("FR", "法国"), CountryInfo("IT", "意大利"), CountryInfo("ES", "西班牙"),
        CountryInfo("PT", "葡萄牙"), CountryInfo("RU", "俄罗斯"), CountryInfo("IN", "印度"), CountryInfo("AU", "澳大利亚"),
        CountryInfo("NZ", "新西兰"), CountryInfo("SG", "新加坡"), CountryInfo("MY", "马来西亚"), CountryInfo("TH", "泰国"),
        CountryInfo("VN", "越南"), CountryInfo("ID", "印度尼西亚"), CountryInfo("PH", "菲律宾"), CountryInfo("CA", "加拿大"),
        CountryInfo("MX", "墨西哥"), CountryInfo("BR", "巴西"), CountryInfo("AR", "阿根廷"), CountryInfo("ZA", "南非"),
    )
    val countries = buildList {
        val byCode = allCountries.associateBy { it.code }
        priorityCodes.mapNotNull(byCode::get).forEach(::add)
        allCountries.filter { it.code !in priorityCodes }.sortedBy { it.name }.forEach(::add)
    }
    val countryOrder = countries.withIndex().associate { it.value.code to it.index }
}

object PresetCarriers {
    data class CarrierPreset(val name: String, val displayName: String, val region: String)
    val presets = listOf(
        CarrierPreset("中国移动", "China Mobile", "CN"), CarrierPreset("中国联通", "China Unicom", "CN"), CarrierPreset("中国电信", "China Telecom", "CN"),
        CarrierPreset("中国移动香港", "CMHK", "HK"), CarrierPreset("香港电讯", "HKT", "HK"), CarrierPreset("3香港", "3HK", "HK"), CarrierPreset("SmarTone", "SmarTone", "HK"),
        CarrierPreset("澳门电讯", "CTM", "MO"), CarrierPreset("3澳门", "3 Macau", "MO"),
        CarrierPreset("中华电信", "Chunghwa Telecom", "TW"), CarrierPreset("台湾大哥大", "Taiwan Mobile", "TW"), CarrierPreset("远传电信", "FarEasTone", "TW"),
        CarrierPreset("NTT docomo", "NTT docomo", "JP"), CarrierPreset("au", "au by KDDI", "JP"), CarrierPreset("Softbank", "Softbank", "JP"), CarrierPreset("Rakuten", "Rakuten Mobile", "JP"),
        CarrierPreset("SK Telecom", "SK Telecom", "KR"), CarrierPreset("KT", "KT Corporation", "KR"), CarrierPreset("LG U+", "LG U+", "KR"),
        CarrierPreset("AT&T", "AT&T", "US"), CarrierPreset("T-Mobile", "T-Mobile USA", "US"), CarrierPreset("Verizon", "Verizon", "US"), CarrierPreset("Sprint", "Sprint", "US"),
        CarrierPreset("EE", "EE", "GB"), CarrierPreset("O2", "O2 UK", "GB"), CarrierPreset("Three", "Three UK", "GB"), CarrierPreset("Vodafone", "Vodafone UK", "GB"),
        CarrierPreset("Singtel", "Singtel", "SG"), CarrierPreset("StarHub", "StarHub", "SG"), CarrierPreset("M1", "M1", "SG"),
        CarrierPreset("Maxis", "Maxis", "MY"), CarrierPreset("Celcom", "Celcom", "MY"), CarrierPreset("Digi", "Digi", "MY"), CarrierPreset("U Mobile", "U Mobile", "MY"),
        CarrierPreset("AIS", "AIS", "TH"), CarrierPreset("DTAC", "DTAC", "TH"), CarrierPreset("True Move H", "True Move H", "TH"),
        CarrierPreset("Viettel", "Viettel Mobile", "VN"), CarrierPreset("Vinaphone", "Vinaphone", "VN"), CarrierPreset("Mobifone", "Mobifone", "VN"),
        CarrierPreset("Telkomsel", "Telkomsel", "ID"), CarrierPreset("Indosat", "Indosat Ooredoo", "ID"), CarrierPreset("XL Axiata", "XL Axiata", "ID"),
        CarrierPreset("Globe", "Globe Telecom", "PH"), CarrierPreset("Smart", "Smart Communications", "PH"), CarrierPreset("DITO", "DITO Telecommunity", "PH"),
        CarrierPreset("Jio", "Reliance Jio", "IN"), CarrierPreset("Airtel", "Bharti Airtel", "IN"), CarrierPreset("Vi", "Vodafone Idea", "IN"),
        CarrierPreset("Telstra", "Telstra", "AU"), CarrierPreset("Optus", "Optus", "AU"), CarrierPreset("Vodafone", "Vodafone AU", "AU"),
        CarrierPreset("Bell", "Bell Mobility", "CA"), CarrierPreset("Rogers", "Rogers Wireless", "CA"), CarrierPreset("Telus", "Telus Mobility", "CA"),
        CarrierPreset("Telekom", "T-Mobile DE", "DE"), CarrierPreset("Vodafone", "Vodafone DE", "DE"), CarrierPreset("O2", "O2 DE", "DE"),
        CarrierPreset("Orange", "Orange FR", "FR"), CarrierPreset("SFR", "SFR", "FR"), CarrierPreset("Free", "Free Mobile", "FR"), CarrierPreset("Bouygues", "Bouygues Telecom", "FR"),
        CarrierPreset("TIM", "Telecom Italia", "IT"), CarrierPreset("Vodafone", "Vodafone IT", "IT"), CarrierPreset("Wind Tre", "Wind Tre", "IT"),
        CarrierPreset("Movistar", "Movistar", "ES"), CarrierPreset("Vodafone", "Vodafone ES", "ES"), CarrierPreset("Orange", "Orange ES", "ES"),
        CarrierPreset("MTS", "MTS", "RU"), CarrierPreset("MegaFon", "MegaFon", "RU"), CarrierPreset("Beeline", "Beeline", "RU"),
        CarrierPreset("Vivo", "Vivo", "BR"), CarrierPreset("Claro", "Claro", "BR"), CarrierPreset("TIM", "TIM Brasil", "BR"),
        CarrierPreset("Personal", "Personal", "AR"), CarrierPreset("Claro", "Claro Argentina", "AR"), CarrierPreset("Movistar", "Movistar Argentina", "AR"),
        CarrierPreset("Telcel", "Telcel", "MX"), CarrierPreset("Movistar", "Movistar Mexico", "MX"), CarrierPreset("AT&T", "AT&T Mexico", "MX"),
        CarrierPreset("MEO", "MEO", "PT"), CarrierPreset("NOS", "NOS", "PT"), CarrierPreset("Vodafone", "Vodafone Portugal", "PT"),
        CarrierPreset("Spark", "Spark NZ", "NZ"), CarrierPreset("One NZ", "One NZ", "NZ"), CarrierPreset("2degrees", "2degrees", "NZ"),
        CarrierPreset("Vodacom", "Vodacom", "ZA"), CarrierPreset("MTN", "MTN South Africa", "ZA"), CarrierPreset("Telkom", "Telkom South Africa", "ZA"),
        CarrierPreset("自定义", "", ""),
    )
}
