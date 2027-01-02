package io.github.samolego.canta.core

/** Package names of the two Shizuku-compatible managers this app can hand the user to. */
const val STELLAR_MANAGER_PACKAGE = "roro.stellar.manager"
const val SHIZUKU_MANAGER_PACKAGE = "moe.shizuku.privileged.api"

/**
 * Brings the runtime manager app to the front: Stellar first (the recommended fork), then the
 * original Shizuku. False when neither is installed or the platform cannot open apps.
 */
fun CantaPlatform.openRuntimeManager(): Boolean =
    openApp(STELLAR_MANAGER_PACKAGE) || openApp(SHIZUKU_MANAGER_PACKAGE)
