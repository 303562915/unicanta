package io.github.samolego.canta.data.battery

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Xiaomi bugreport parser: battery facts plus optional hardware rows from the selected dump. */
class BatteryLogParserTest {

    private val sample = listOf(
        "== dumpstate: 2025-06-01 12:34:56",
        "[persist.sys.timezone]: [Asia/Shanghai]",
        "Build fingerprint: 'Xiaomi/shennong/shennong:15/AQ3A.240812.002/OS2.0.1.0.VNMCNXM:user/release-keys'",
        "DUMP OF SERVICE android.hardware.display.IDisplayManager/default:",
        "Screen: Samsung (CSOT), 6.67 inches",
        "",
        "DUMP OF SERVICE meminfo:",
        "Physical memory: 12GB, Micron",
        "",
        "DUMP OF SERVICE android.os.storage.IStorageManager/default:",
        "[ro.product.marketname]: [Redmi K70]",
        "Storage: 256GB, SK hynix, HN8T174EJKX075 X104",
        "Storage wear: A 10%~20%, B 0%~10%",
        "",
        "Estimated battery capacity: 4400 mAh",
        "Last learned battery capacity: 4350 mAh",
        "Min learned battery capacity: 4300 mAh",
        "Max learned battery capacity: 4500 mAh",
        "batteryFullChargeDesignCapacityUah: 5000000",
        "DUMP OF SERVICE android.hardware.health.IHealth/default:",
        "  cycle count: 120",
        "  Full charge: 4600000",
        "getHealthInfo -> HealthInfo{ batteryChargeCounter=1 }",
        "Estimated battery capacity: 9999 mAh",
    )

    @Test
    fun parsesBatteryAndHardwareFields() {
        val parser = BatteryLogParser()
        sample.forEach(parser::feed)
        val record = parser.finish()
        assertEquals(1748752496L, record?.log_capture_time)
        assertEquals(4400, record?.estimated_battery_capacity)
        assertEquals(4350, record?.last_learned_battery_capacity)
        assertEquals(4300, record?.min_learned_battery_capacity)
        assertEquals(4500, record?.max_learned_battery_capacity)
        assertEquals(5000, record?.design_capacity)
        assertEquals(4600, record?.hardware_capacity)
        assertEquals(120, record?.cycle_count)
        assertEquals("Xiaomi", record?.phone_brand)
        assertEquals("shennong", record?.nickname)
        assertEquals("OS2.0.1.0.VNMCNXM", record?.system_version)
        assertEquals("Redmi K70", record?.market_name)
        assertEquals("6.67 inch", record?.screen_size)
        assertEquals("Samsung (CSOT)", record?.screen_vendor)
        assertEquals(12, record?.memory_size_gb)
        assertEquals("Micron", record?.memory_vendor)
        assertEquals(256, record?.storage_size_gb)
        assertEquals("SK hynix", record?.storage_vendor)
        assertEquals("256GB, SK hynix, HN8T174EJKX075 X104", record?.storage_model)
        assertEquals("10%~20%", record?.storage_health_a)
        assertEquals("0%~10%", record?.storage_health_b)
    }

    @Test
    fun parsesBracketedPropertiesAndNormalizesScreenSize() {
        val parser = BatteryLogParser()
        (sample.take(3) + listOf(
            "DUMP OF SERVICE android.hardware.display.IDisplayManager/default:",
            "[ro.vendor.display.size]: [Samsung (CSOT), 6.67 inches]",
            "",
            "DUMP OF SERVICE meminfo:",
            "[ro.boot.ddr.size]: [12GB]",
            "[ro.boot.ddr.vendor]: [Micron]",
            "",
            "DUMP OF SERVICE android.os.storage.IStorageManager/default:",
            "[ro.boot.ufs.size]: [256GB]",
            "[ro.boot.ufs.vendor]: [SK hynix]",
            "[ro.boot.ufs.model]: [HN8T174EJKX075 X104]",
            "[ro.boot.ufs.model]: [A 10%~20%, B 0%~10%]",
            "Wear: A 10%~20%, B 0%~10%",
        ) + sample.drop(8)).forEach(parser::feed)
        val row = parser.finish()
        assertEquals("6.67 inch", row?.screen_size)
        assertEquals("Samsung (CSOT)", row?.screen_vendor)
        assertEquals(12, row?.memory_size_gb)
        assertEquals("Micron", row?.memory_vendor)
        assertEquals(256, row?.storage_size_gb)
        assertEquals("SK hynix", row?.storage_vendor)
        assertEquals("HN8T174EJKX075 X104", row?.storage_model)
        assertEquals("10%~20%", row?.storage_health_a)
        assertEquals("0%~10%", row?.storage_health_b)
    }

    @Test
    fun unrelatedSectionsCannotPopulateHardwareAndRepeatedKeysInSeparateSectionsAreRead() {
        val parser = BatteryLogParser()
        (sample.take(3) + listOf(
            "DUMP OF SERVICE media.camera/default:",
            "ro.product.marketname: Fake Model",
            "ro.product.model: Fake Model",
            "[ro.vendor.display.size]: [Vendor Panel, 6.1 inches]",
            "[ro.boot.ddr.vendor]: [Samsung 24GB]",
            "[ro.boot.ufs.size]: [512GB]",
            "[ro.boot.ufs.model]: [unrelated flash metadata]",
            "storage: Micron",
            "Storage wear: A 95%, B 90%",
            "",
            "DUMP OF SERVICE android.hardware.display.IDisplayManager/default:",
            "ro.product.marketname: Redmi K70",
            "[ro.vendor.display.size]: [Samsung (CSOT), 6.67 inches]",
            "",
            "DUMP OF SERVICE meminfo:",
            "[ro.boot.ddr.vendor]: [Micron 12GB]",
            "",
            "DUMP OF SERVICE android.os.storage.IStorageManager/default:",
            "[ro.boot.ufs.size]: [256GB]",
            "[ro.boot.ufs.vendor]: [SK hynix]",
            "[ro.boot.ufs.model]: [HN8T174EJKX075 X104]",
            "Wear: A 10%~20%, B 0%~10%",
            "",
            "DUMP OF SERVICE android.hardware.health.IHealth/default:",
            "cycle count: 10",
            "Full charge: 5000000",
            "getHealthInfo -> HealthInfo{ }",
        ) + sample.drop(3).filterNot { it.contains("IHealth/default") || it.contains("cycle count") ||
            it.contains("Full charge") || it.contains("getHealthInfo") }).forEach(parser::feed)
        val row = parser.finish()
        assertEquals("Redmi K70", row?.market_name)
        assertEquals("HN8T174EJKX075 X104", row?.storage_model)
        assertEquals("Samsung (CSOT)", row?.screen_vendor)
        assertEquals("6.67 inch", row?.screen_size)
        assertEquals(12, row?.memory_size_gb)
        assertEquals("Micron", row?.memory_vendor)
        assertEquals(256, row?.storage_size_gb)
        assertEquals("SK hynix", row?.storage_vendor)
        assertEquals("10%~20%", row?.storage_health_a)
        assertEquals("0%~10%", row?.storage_health_b)
    }

    @Test
    fun v816SystemVersionBecomesOs1() {
        val parser = BatteryLogParser()
        sample.map {
            if (it.startsWith("Build fingerprint:")) {
                "Build fingerprint: 'Xiaomi/shennong/shennong:16/AQ3A.240812.002/V816.0.1.0.VNMCNXM:user/release-keys'"
            } else it
        }.forEach(parser::feed)
        assertEquals("OS1.0.1.0.VNMCNXM", parser.finish()?.system_version)
    }

    @Test
    fun parsesHardwareFromRedmiK70HyperOsDumpFormat() {
        val parser = BatteryLogParser()
        listOf(
            "== dumpstate: 2026-12-17 12:21:41",
            "[persist.sys.timezone]: [Asia/Shanghai]",
            "Build fingerprint: 'Redmi/vermeer/vermeer:17/CP2A.260605.016/OS4.0.2.0.XNKCNXM:user/release-keys'",
            "[persist.private.device_name]: [Redmi K70]",
            "[ro.vendor.display.type]: [oled]",
            "DUMP OF SERVICE CRITICAL display:",
            "mViewports=[DisplayViewport{type=INTERNAL, valid=true, isActive=true, displayId=0, uniqueId='local:4630946738963277955', physicalPort=131, orientation=0, densityDpi=560, xDpi=526.273, yDpi=526.084, logicalFrame=Rect(0, 0 - 1080, 2400), physicalFrame=Rect(0, 0 - 1440, 3200), deviceWidth=1440, deviceHeight=3200}]",
            "DisplayDeviceInfo{内置屏幕: uniqueId=\"local:4630946738963277955\", 1440 x 3200, modeId 2, density 560, 526.273 x 526.084 dpi}",
            "MemTotal:       11458984 kB",
            "------ UFS/MMC mv (/proc/mv) ------",
            "D: 0xff 12",
            "U: 0x01ad 256 HN8T174EJKX075 X104",
            "------ UFS health desc (/sys/devices/virtual/mi_memory/mi_memory_device/ufshcd0/dump_health_desc) ------",
            "Device Descriptor[Byte offset 0x3]: bDeviceLifeTimeEstA = 0x2",
            "Device Descriptor[Byte offset 0x4]: bDeviceLifeTimeEstB = 0x1",
            "------ 0.009s was the duration of 'UFS health desc' ------",
            "------ UFS capacity (/sys/devices/platform/soc/1d84000.ufshc/geometry_descriptor/raw_device_capacity) ------",
            "0x000000001DCBC000",
            "------ 0.001s was the duration of 'UFS capacity' ------",
            "DUMP OF SERVICE android.hardware.health.IHealth/default:",
            "cycle count: 1728",
            "Full charge: 3514000",
            "Estimated battery capacity: 4400 mAh",
            "Last learned battery capacity: 4350 mAh",
            "Min learned battery capacity: 4300 mAh",
            "Max learned battery capacity: 4500 mAh",
            "getHealthInfo -> HealthInfo{ batteryFullChargeDesignCapacityUah: 5000000 }",
        ).forEach(parser::feed)
        val row = parser.finish()
        assertEquals("Redmi K70", row?.market_name)
        assertEquals("OLED", row?.screen_vendor)
        assertEquals("6.7 inch", row?.screen_size)
        assertEquals(12, row?.memory_size_gb)
        assertEquals(256, row?.storage_size_gb)
        assertEquals("HN8T174EJKX075 X104", row?.storage_model)
        assertEquals("10%~20%", row?.storage_health_a)
        assertEquals("0%~10%", row?.storage_health_b)
        assertEquals(1728, row?.cycle_count)
        assertEquals(3514, row?.hardware_capacity)
        assertEquals(5000, row?.design_capacity)
    }

    @Test
    fun missingHealthBlockYieldsNull() {
        val parser = BatteryLogParser()
        sample.filterNot { it.contains("IHealth/default") || it.contains("cycle count") }.forEach(parser::feed)
        assertNull(parser.finish())
    }

    @Test
    fun missingOptionalHardwareFieldsStayEmpty() {
        val parser = BatteryLogParser()
        sample.filterNot {
            it.startsWith("[ro.product.marketname]") || it.startsWith("DUMP OF SERVICE android.hardware.display") ||
                it.startsWith("Screen:") || it == "DUMP OF SERVICE meminfo:" || it.startsWith("Physical memory:") ||
                it == "DUMP OF SERVICE android.os.storage.IStorageManager/default:" || it.startsWith("Storage:") ||
                it.startsWith("Storage wear:")
        }.forEach(parser::feed)
        val row = parser.finish()
        assertEquals("", row?.market_name)
        assertEquals("", row?.screen_size)
        assertEquals(0, row?.memory_size_gb)
        assertEquals("", row?.memory_vendor)
        assertEquals(0, row?.storage_size_gb)
        assertEquals("", row?.storage_vendor)
        assertEquals("", row?.storage_model)
        assertEquals("", row?.storage_health_a)
        assertEquals("", row?.storage_health_b)
    }

    @Test
    fun healthUsesLearnedAverageOverDesign() {
        val parser = BatteryLogParser()
        sample.forEach(parser::feed)
        val record = parser.finish()!!
        assertEquals(4437.5, record.averageCapacity, 0.0001)
        assertEquals(88.75, record.healthPercent, 0.0001)
    }
}
