package io.github.samolego.canta.core

/**
 * Only an explicitly labelled "show icon and open" action may restore an ordinary launcher.
 * Restore is permanent: even a failed/uncertain start must never disable the Activity again.
 */
internal suspend fun openLauncherEntry(
    requiresIconRestore: Boolean,
    restoreIcon: suspend () -> TweakRun,
    refreshVisibleState: suspend () -> Boolean,
    onIconShown: () -> Unit,
    launch: suspend () -> TweakRun,
): TweakRun {
    if (requiresIconRestore) {
        var visible = false
        val restored = try {
            restoreIcon()
        } finally {
            // Refresh even after a lost reply: restoration may already have taken effect.
            visible = refreshVisibleState()
        }
        if (!restored.ok || restored.mayStillRun) return restored.copy(ok = false)
        if (!visible) return TweakRun(ok = false, failure = TweakFailure.Broken)
        onIconShown()
    }
    return try {
        launch()
    } finally {
        // An alias target may have changed since the row was rendered. Never upgrade a direct
        // open into restoration; refresh the row so the next action has the correct label.
        refreshVisibleState()
    }
}

/** `am start -W` may print an error or timeout yet exit zero. Only its explicit success counts. */
internal fun launcherStartConfirmed(exitCode: Int, output: String): Boolean {
    val lines = output.lineSequence().map(String::trim).toList()
    return exitCode == 0 && lines.count { it == "Status: ok" } == 1 &&
        lines.none { line ->
            line.startsWith("Error", ignoreCase = true) ||
                line.contains("Exception") ||
                (line.startsWith("Status:") && line != "Status: ok")
        }
}
