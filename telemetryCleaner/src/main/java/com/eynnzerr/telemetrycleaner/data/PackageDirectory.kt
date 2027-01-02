package com.eynnzerr.telemetrycleaner.data

import com.eynnzerr.telemetrycleaner.R

/** Firmware families represented by the bundled package directory. */
internal enum class PackageFamily { CROSS_VENDOR, COLOR_OS, XIAOMI, VIVO, HUAWEI, HONOR, FLYME, NUBIA, MOTOROLA }

/**
 * Exact component identities for scans. A carrier component may serve multiple carriers.
 * Each physical package is listed once.
 */
internal object PackageDirectory {
    /** Known package variants grouped by their documented firmware family. */
    val groups: Map<PackageFamily, List<PackageEntry>> = mapOf(
        PackageFamily.CROSS_VENDOR to listOf(
            PackageEntry("com.mobiletools.systemhelper", "SystemHelper", setOf(Carrier.UNICOM), R.string.purpose_helper),
        ),
        PackageFamily.COLOR_OS to listOf(
            PackageEntry("com.oppo.ctautoregist", "CTAutoRegist", setOf(Carrier.TELECOM), R.string.purpose_cta),
            PackageEntry("com.coloros.regservice", "RegService", setOf(Carrier.MOBILE), R.string.purpose_color_dm),
            PackageEntry("com.oplus.olc", "OLC", emptySet(), R.string.purpose_olc),
        ),
        PackageFamily.XIAOMI to listOf(
            PackageEntry("com.xiaomi.registration", "AutoRegistration", setOf(Carrier.TELECOM), R.string.purpose_xm_cta),
            PackageEntry("com.miui.dmregservice", "RegService", setOf(Carrier.MOBILE), R.string.purpose_xm_dm),
            PackageEntry("com.xiaomi.security.onetrack", "SecurityOnetrackService", emptySet(), R.string.purpose_onetrack),
            PackageEntry("com.miui.misightservice", "MiSightService", emptySet(), R.string.purpose_misight),
            PackageEntry("com.miui.analytics", "Analytics", emptySet(), R.string.purpose_analytics),
        ),
        PackageFamily.VIVO to listOf(
            PackageEntry("com.vivo.devicereg", "Device Management", setOf(Carrier.MOBILE, Carrier.TELECOM), R.string.purpose_vivo),
        ),
        PackageFamily.HUAWEI to listOf(
            PackageEntry(
                "com.huawei.android.UEInfoCheck",
                "UEInfoCheck",
                setOf(Carrier.TELECOM, Carrier.UNICOM),
                R.string.purpose_hw_ue,
            ),
            PackageEntry("com.huawei.android.AutoRegSms", "AutoRegSms", setOf(Carrier.TELECOM), R.string.purpose_hw_sms),
            PackageEntry("com.huawei.regservice", "RegService", setOf(Carrier.MOBILE), R.string.purpose_hw_dm),
        ),
        PackageFamily.HONOR to listOf(
            PackageEntry(
                "com.hihonor.android.UEInfoCheck",
                "UEInfoCheck",
                setOf(Carrier.TELECOM, Carrier.UNICOM),
                R.string.purpose_honor_ue,
            ),
            PackageEntry("com.hihonor.android.AutoRegSms", "AutoRegSms", setOf(Carrier.TELECOM), R.string.purpose_honor_sms),
            PackageEntry("com.hihonor.regservice", "RegService", setOf(Carrier.MOBILE), R.string.purpose_honor_dm),
        ),
        PackageFamily.FLYME to listOf(
            PackageEntry("com.meizu.regservice", "RegService", setOf(Carrier.MOBILE), R.string.purpose_flyme),
        ),
        PackageFamily.MOTOROLA to listOf(
            PackageEntry(
                "com.motorola.regservice",
                "RegService",
                setOf(Carrier.MOBILE, Carrier.TELECOM),
                R.string.purpose_moto,
            ),
        ),
        PackageFamily.NUBIA to listOf(
            PackageEntry("cn.nubia.register", "RegisterApplication", setOf(Carrier.TELECOM), R.string.purpose_nubia),
        ),
    )

    /** Indexes every directory entry by the exact package name used for scanning. */
    val variants = groups.values.flatten().associateBy(PackageEntry::packageName)

    /** Components whose shell restrictions warrant setup advice before a manual action. */
    val protectedByRom = setOf("com.oplus.olc", "com.vivo.devicereg")
}
