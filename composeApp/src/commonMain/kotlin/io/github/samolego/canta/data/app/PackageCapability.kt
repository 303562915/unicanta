package io.github.samolego.canta.data.app

import io.github.samolego.canta.core.PrivilegeKind

/**
 * 这个包在本机的「卸载 / 停用」上处在哪一档：先说出来，别等人点了才吃到一句拒绝。
 *
 * 三档而不是布尔，因为厂商的保护名单在外壳这一侧读不到：能证的写 [ALLOWED]/[BLOCKED]，证不了的
 * 写 [UNSURE]。「不知道」是这条链上诚实的答案——把它写成"可以"，用户点下去照样失败，那这条提示
 * 就是负资产。
 */
enum class CapabilityVerdict {
    /** 有据可循地说：这台机器上这条路是通的。 */
    ALLOWED,

    /** 没有证据能下结论：厂商名单看不到，试一次才知道。 */
    UNSURE,

    /** 有据可循地说：这台 ROM 对它自己的系统包有硬规则，换身份也不一定有用。 */
    BLOCKED,
}

/**
 * 一行两个答案：[uninstall] 是「能不能卸」，[disable] 是「能不能停用/冻结」。
 *
 * @param note 为什么不是 [CapabilityVerdict.ALLOWED]：长按提示与详情页用它说清是哪台 ROM 的哪条规则。
 */
data class PackageCapability(
    val uninstall: CapabilityVerdict,
    val disable: CapabilityVerdict,
    val note: String = "",
) {
    /** 两个都能做，列表上就不必画标记。 */
    val isClean: Boolean
        get() = uninstall == CapabilityVerdict.ALLOWED && disable == CapabilityVerdict.ALLOWED
}

/** 厂商这一侧的分类，只分到会影响判断的那几档。 */
private enum class Vendor { XIAOMI, VIVO, OPLUS, OTHER }

/** 各家把自家系统包拦在自家门口时用的包名前缀（来自实测被拒的那些包名）。 */
private val VIVO_PREFIXES = listOf("com.vivo.", "com.bbk.", "com.iqoo.")
private val OPLUS_PREFIXES = listOf("com.coloros.", "com.oplus.", "com.oppo.", "com.realme.")

/**
 * 这台手机上一个包能不能卸、能不能停用。
 *
 * 判断只用三样东西：包是不是系统应用、这台 ROM 是谁家的、当前走的是哪条权限通道。规则全部来自
 * 线上的失败上报（`operation_failures`，2026-11-22 起），不是猜的：
 *
 *  - 小米/红米（HyperOS / MIUI）的 shell 身份停用**任何**系统包都被拒，原话
 *    `SecurityException: Cannot disable system packages.`（近 48 小时 197 次 / 35 台设备）。root
 *    身份下换了一句 `Cannot disable miui core packages.`，说明核心包连 root 也拒，非核心包未知。
 *  - vivo / iQOO（Funtouch / OriginOS）对自家包一律 `Cannot disable <pkg> no root permission`，
 *    而 `com.vivo.cota` 在 **root 通道**下同样被拒——那条路对它是死的。
 *  - ColorOS 的 `OplusForbidHideOrDisableManager` 连 Dhizuku 的暂停也拦（见 `TelemetryGuideScreen`）。
 *  - Dhizuku 共享的是设备所有者，不是 shell：卸载能走、暂停常被系统保护包拒
 *    （`dhizuku refused to suspend this package`）。
 *
 * @param rom [io.github.samolego.canta.util.DeviceProfile.rom]，小写（`hyperos`、`funtouch`…）。
 * @param privilege 当前这条链实际在走的通道。
 */
fun capabilityOf(app: AppInfo, rom: String, privilege: PrivilegeKind): PackageCapability {
    if (privilege == PrivilegeKind.NONE) {
        // 没有任何通道：两个动作都发不出去，跟包是什么无关。
        return PackageCapability(
            uninstall = CapabilityVerdict.BLOCKED,
            disable = CapabilityVerdict.BLOCKED,
            note = "现在没有可用的权限，先去设置里授权 Shizuku / root / Dhizuku。",
        )
    }
    // 第三方应用：两条路都通，停用还能原样解冻。系统包才轮到 ROM 的规则。
    if (!app.isSystemApp) return PackageCapability(CapabilityVerdict.ALLOWED, CapabilityVerdict.ALLOWED)

    val vendor = vendorOf(rom, app.packageName)
    val byRom = when (vendor) {
        Vendor.XIAOMI -> PackageCapability(
            uninstall = CapabilityVerdict.ALLOWED,
            disable = if (privilege == PrivilegeKind.SHIZUKU) {
                CapabilityVerdict.BLOCKED
            } else {
                // root 下核心包仍被拒；Dhizuku 走的是暂停，两码事，都不敢保证。
                CapabilityVerdict.UNSURE
            },
            note = if (privilege == PrivilegeKind.SHIZUKU) {
                "小米/红米禁止 shell 停用系统应用（Cannot disable system packages）：这台机器上要动它只能卸载。"
            } else {
                "小米/红米对系统包另有名单（Cannot disable miui core packages）：核心包连 root 也拒。"
            },
        )

        Vendor.VIVO -> PackageCapability(
            uninstall = CapabilityVerdict.UNSURE,
            disable = CapabilityVerdict.UNSURE,
            note = "vivo / iQOO 把自家系统包列在保护名单里（no root permission），部分包换 root 也一样被拒。",
        )

        Vendor.OPLUS -> PackageCapability(
            uninstall = CapabilityVerdict.UNSURE,
            disable = CapabilityVerdict.UNSURE,
            note = "ColorOS 按包自己的元数据拦自家包：停用连 Dhizuku 也会被拒。",
        )

        Vendor.OTHER -> if (privilege == PrivilegeKind.DHIZUKU) {
            PackageCapability(
                uninstall = CapabilityVerdict.ALLOWED,
                disable = CapabilityVerdict.UNSURE,
                note = "Dhizuku 共享的是设备所有者：卸载能走，暂停常被系统保护包拒绝。",
            )
        } else {
            PackageCapability(
                uninstall = CapabilityVerdict.ALLOWED,
                disable = CapabilityVerdict.UNSURE,
                note = "系统应用能不能停用取决于这台 ROM 的保护名单，试一次才知道。",
            )
        }
    }
    // 已经停着的包：能不能停用这件事已经有答案了——它就停在那里。再说一句"停不了"只是自相矛盾
    // （用户会以为列表在说另一个包），所以这一格直接按事实写。
    return if (app.isDisabled) {
        PackageCapability(uninstall = byRom.uninstall, disable = CapabilityVerdict.ALLOWED)
    } else {
        byRom
    }
}

/** 这个包落进哪一家的规则里：包名前缀先决，其次是 ROM 家族。 */
private fun vendorOf(rom: String, packageName: String): Vendor {
    val pkg = packageName.lowercase()
    return when {
        pkg.startsWithAny(VIVO_PREFIXES) -> Vendor.VIVO
        pkg.startsWithAny(OPLUS_PREFIXES) -> Vendor.OPLUS
        rom.lowercase() in setOf("hyperos", "miui") -> Vendor.XIAOMI
        rom.lowercase() in setOf("funtouch", "originos") -> Vendor.VIVO
        rom.lowercase() in setOf("coloros", "realmeui") -> Vendor.OPLUS
        else -> Vendor.OTHER
    }
}

private fun String.startsWithAny(prefixes: List<String>): Boolean = prefixes.any { startsWith(it) }
