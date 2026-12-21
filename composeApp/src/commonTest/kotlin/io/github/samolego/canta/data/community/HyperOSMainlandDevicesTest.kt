package io.github.samolego.canta.data.community

import kotlin.test.Test
import kotlin.test.assertEquals

class HyperOSMainlandDevicesTest {
    @Test
    fun keepsOnlyCodenamesPresentInTheChinaRomIndex() {
        val rows = listOf(
            device("vermeer", "Redmi K70", "Redmi"),
            device("rothko", "Redmi K70 至尊版", "Redmi"),
            device("rothko", "小米 14T Pro", "Xiaomi"),
            device("degas", "小米 14T", "Xiaomi"),
            device("goya", "小米 15T", "Xiaomi"),
            device("warsaw", "REDMI K90 至尊版", "Redmi"),
            device("warsaw_k100", "REDMI K100", "Redmi"),
            device("outside", "Redmi 99", "Redmi"),
        )
        val selected = selectHyperOSMainlandModels(rows, setOf("rothko", "warsaw", "warsaw_k100"))
        assertEquals(listOf("Redmi K70 至尊版", "REDMI K90 至尊版", "REDMI K100"), selected.map { it.deviceName })
    }

    @Test
    fun domesticAliasesKeepRedmiNameInsteadOfOverseasXiaomiTName() {
        val rows = listOf(
            device("corot", "小米 13T Pro", "Xiaomi"),
            device("corot", "Redmi K60 至尊版", "Redmi"),
            device("redmi-only", "Redmi K60 Pro", "Redmi"),
        )
        val selected = selectHyperOSMainlandModels(rows, setOf("corot", "redmi-only"))
        assertEquals(listOf("Redmi K60 至尊版", "Redmi K60 Pro"), selected.map { it.deviceName })
    }

    private fun device(codename: String, name: String, brand: String) = HyperOSDevice(
        codename = codename,
        deviceName = name,
        brand = brand,
        sourceUrl = "https://hyperos.fans/zh/devices/$codename",
        supports = listOf("OS4"),
        regions = listOf("cn"),
    )
}
