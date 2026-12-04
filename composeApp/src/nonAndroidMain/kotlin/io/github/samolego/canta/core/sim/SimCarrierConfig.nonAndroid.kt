package io.github.samolego.canta.core.sim

/**
 * 桌面 / 网页这一侧的 `SimCarrierConfig`：它们连的是**另一台**手机，改不了那台机器的 carrier
 * config（那要走设备上的 Shizuku，不是通过 adb 的包管理器能做到的）。
 *
 * 所以这里只回答"这台机器上读不到"，界面照 [SimBlock.NO_RUNTIME] 那一句画——工具页那一行在
 * 非 Android 目标上是"看得到、进去看得懂、但按钮不可用"，而不是假装能改。
 */
actual object SimCarrierConfig {

    actual suspend fun slots(): SimSlots = SimSlots.Blocked(SimBlock.NO_RUNTIME)

    actual suspend fun apply(subId: Int, countryIso: String?, carrierName: String?): SimWrite =
        SimWrite.Refused("SIM carrier config is only available on the phone itself")

    actual suspend fun reset(subId: Int): SimWrite =
        SimWrite.Refused("SIM carrier config is only available on the phone itself")

    actual suspend fun requestAccess(): Boolean = false
}
