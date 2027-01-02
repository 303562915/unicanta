@file:OptIn(ExperimentalSerializationApi::class)

package io.github.samolego.canta.packages

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

/**
 * Bumped whenever the helper's commands or messages change incompatibly.
 * The helper artifact is re-pushed by checksum anyway; this is reported by
 * the helper's `version` command for diagnostics.
 */
const val PROTOCOL_VERSION = 5

/*
 * Wire format between the on-device ADB helper and Canta, encoded with
 * kotlinx-serialization-protobuf. Never renumber or reuse a field number.
 *
 * All defaults are proto3 zero values on purpose: zero-valued fields are
 * omitted when encoding, so any other default would change their meaning.
 */

/** Everything Canta knows about a single package on the device. */
@Serializable
data class PackageDetails(
    @ProtoNumber(1) val packageName: String = "",
    /** User-visible app label, or empty when unknown. */
    @ProtoNumber(2) val label: String = "",
    /** Version name, or empty when unknown. */
    @ProtoNumber(3) val versionName: String = "",
    @ProtoNumber(4) val versionCode: Long = 0,
    /** Whether the app is disabled. Negative so a zero-valued message means "enabled". */
    @ProtoNumber(5) val disabled: Boolean = false,
    /** Size of the base APK plus all split APKs in bytes, or 0 when unknown. */
    @ProtoNumber(6) val apkSize: Long = 0,
    @ProtoNumber(7) val isSystem: Boolean = false,
    /** Whether the package is installed for the current user. */
    @ProtoNumber(8) val installed: Boolean = false,
    /** Whether this is a system app with an update installed over it. */
    @ProtoNumber(9) val hasSystemUpdate: Boolean = false,
    /**
     * The package that installed this app (a store, a sideload, the system image), or empty when
     * the platform does not say. Part of the snapshot kept before an uninstall: it is how a user
     * later tells what "came back" means and where the app should be reinstalled from.
     */
    @ProtoNumber(10) val installerPackage: String = "",
    /**
     * When the app was first installed, in epoch milliseconds, or 0 when unknown. Zero-valued so
     * a message without it reads as "unknown" rather than as 1970.
     */
    @ProtoNumber(11) val firstInstallTime: Long = 0,
    /**
     * Whether a person (or a tool like Canta) turned this package off, rather than the ROM doing it
     * on its own.
     *
     * `ApplicationInfo.enabled` cannot tell the two apart, and the frozen list depended on it. The
     * distinction is the package's own enabled setting: `DISABLED_USER` is a decision someone made
     * (Canta's freeze, `pm disable-user`), while `DISABLED` is what ROMs use for their battery /
     * app-freeze management and `DISABLED_UNTIL_USED` is what a build ships — neither belongs on
     * the frozen list.
     */
    @ProtoNumber(12) val disabledByUser: Boolean = false,
    /**
     * Whether the platform currently keeps this package paused (Android 7+ `suspended`).
     *
     * Suspension is policy state, not component state: an app a person paused reads as enabled to
     * `PackageManager` and its `ApplicationInfo` carries no flag for it, so the reader has to ask
     * the package service. Separate from [disabled] on purpose — the two are different levers with
     * different restore paths, and the frozen list shows both.
     */
    @ProtoNumber(13) val suspended: Boolean = false,
)

/** Same rule as `ApplicationInfo.canResetToFactory`, for packages read through the helper. */
val PackageDetails.canResetToFactory: Boolean
    get() = isSystem && hasSystemUpdate

/** The name to show: the app's label, else the last segment of its package name. */
val PackageDetails.displayName: String
    get() = label.ifEmpty { packageName.substringAfterLast('.') }

/**
 * The order Canta lists apps in: installed apps first, then uninstalled ones,
 * each alphabetically (case-insensitive) by [displayName].
 */
fun List<PackageDetails>.inDisplayOrder(): List<PackageDetails> =
    sortedWith(compareBy({ !it.installed }, { it.displayName.lowercase() }))

@Serializable
data class PackageDetailsList(
    @ProtoNumber(1) val protocolVersion: Int = 0,
    @ProtoNumber(2) val packages: List<PackageDetails> = emptyList(),
)

/** One icon, streamed by the helper as its own message. */
@Serializable
data class AppIcon(
    @ProtoNumber(1) val packageName: String = "",
    /** PNG-encoded icon. */
    @ProtoNumber(2) val png: ByteArray = ByteArray(0),
) {
    override fun equals(other: Any?): Boolean =
        other is AppIcon && packageName == other.packageName && png.contentEquals(other.png)

    override fun hashCode(): Int = 31 * packageName.hashCode() + png.contentHashCode()
}
