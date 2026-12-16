package io.github.samolego.canta.data.battery

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** 参考项目 Ozx-68102/XiaomiLog2Battery `src/analysis/parser.py` 的字段口径。 */
class BatteryLogParserTest {

    private val sample = listOf(
        "== dumpstate: 2025-06-01 12:34:56",
        "[persist.sys.timezone]: [Asia/Shanghai]",
        "Build fingerprint: 'Xiaomi/shennong/shennong:15/AQ3A.240812.002/OS2.0.1.0.VNMCNXM:user/release-keys'",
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
    fun parsesAllElevenFields() {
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
    }

    @Test
    fun v816SystemVersionBecomesOs1() {
        val parser = BatteryLogParser()
        val lines = sample.map {
            if (it.startsWith("Build fingerprint:")) {
                "Build fingerprint: 'Xiaomi/shennong/shennong:16/AQ3A.240812.002/V816.0.1.0.VNMCNXM:user/release-keys'"
            } else {
                it
            }
        }
        lines.forEach(parser::feed)
        assertEquals("OS1.0.1.0.VNMCNXM", parser.finish()?.system_version)
    }

    @Test
    fun missingHealthBlockYieldsNull() {
        val parser = BatteryLogParser()
        sample.filterNot { it.contains("IHealth/default") || it.contains("cycle count") }.forEach(parser::feed)
        assertNull(parser.finish())
    }

    @Test
    fun healthUsesLearnedAverageOverDesign() {
        val parser = BatteryLogParser()
        sample.forEach(parser::feed)
        val record = parser.finish()!!
        // (4350 + 4300 + 4500 + 4600) / 4 = 4437.5；4437.5 / 5000 = 88.75%
        assertEquals(4437.5, record.averageCapacity, 0.0001)
        assertEquals(88.75, record.healthPercent, 0.0001)
    }
}
