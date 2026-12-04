package io.github.samolego.canta.core.sim

/**
 * 一个 SIM 槽位的现状：它是哪个 subId，运营商名是什么，以及**已经写进去的覆盖配置**。
 *
 * [countryIso] / [carrierOverride] 为空表示那一项没被覆盖——也就是系统的默认值，不是"空字符串"。
 */
data class SimSlot(
    val slot: Int,
    val subId: Int,
    val carrierName: String,
    val countryIso: String? = null,
    val carrierOverride: String? = null,
) {
    /** 覆盖配置里有没有东西：没有就显示"没有设置覆盖"。 */
    val hasOverride: Boolean get() = countryIso != null || carrierOverride != null
}

/** 为什么现在读不到 SIM。每一种只对应一句要说给用户的话，也各只对应一个该做的动作。 */
enum class SimBlock {
    /** Shizuku（或 Stellar / Sui）没在运行。 */
    NO_RUNTIME,

    /** 运行时装在，但本应用没被授权。 */
    NO_PERMISSION,

    /** 运行时和授权都齐了，可这台手机没插卡 / 卡没被识别。 */
    NO_SIM,

    /** 电话服务能连上，但读配置那一步没答上来（ROM 改了签名、或 SELinux 拦了）。 */
    READ_FAILED,
}

/** [SimCarrierConfig.slots] 的两种结果：读到了一张张卡，或者卡在哪一步。 */
sealed interface SimSlots {
    data class Loaded(val slots: List<SimSlot>) : SimSlots
    data class Blocked(val reason: SimBlock) : SimSlots
}

/** 一次写入 / 还原的结果。失败带一句原文：拒绝是框架给的，不是猜的。 */
sealed interface SimWrite {
    data object Ok : SimWrite
    data class Refused(val message: String) : SimWrite
}

/**
 * 改 SIM 卡的「国家码」和「运营商名称覆盖」——免 root，走 Shizuku 把
 * `carrier_config` 服务的 `ICarrierConfigLoader` 当自己的身份调。
 *
 * 这段是 [Nrfr](https://github.com/Ackites/Nrfr)（Apache-2.0）的 `CarrierConfigManager` 移植过来的：
 * 同样是 `overrideConfig(subId, bundle, persistent = true)`，同样在 `sim_country_iso_override_string`
 * 与 `carrier_name_string` 两个键上写。区别只在宿主：原项目是一个独立 App、只认 Shizuku；
 * 这里挂在 Canta 的工具页里，权限判断沿用 [io.github.samolego.canta.core.shizuku.ShizukuPermission]。
 *
 * 全部方法都是 `suspend`：真正的 binder 调用在 IO 线程上跑，界面那一侧不用自己记得切线程。
 */
expect object SimCarrierConfig {

    /** 这台手机上的 SIM 卡，以及每张卡已经写进去的覆盖配置。 */
    suspend fun slots(): SimSlots

    /**
     * 把 [countryIso]（两位字母，会转小写）和 [carrierName] 写到 [subId] 上。
     *
     * 传 null 的那一项不动。两项都传 null 等于什么都不做，所以界面上至少要选一项才允许按下按钮。
     */
    suspend fun apply(subId: Int, countryIso: String?, carrierName: String?): SimWrite

    /** 把 [subId] 上的覆盖配置整份撤掉，回到系统默认。 */
    suspend fun reset(subId: Int): SimWrite

    /** 申请运行时权限（Shizuku 的授权弹窗）；返回这次有没有拿到。 */
    suspend fun requestAccess(): Boolean
}
