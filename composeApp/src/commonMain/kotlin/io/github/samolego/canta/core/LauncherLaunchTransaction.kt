package io.github.samolego.canta.core

/** Blocking transaction used by the root app_process entry while holding its process-wide file lock. */
internal class LauncherLaunchTransaction(
    private val previous: Int,
    private val temporary: Int,
    private val read: () -> Int,
    private val write: (Int) -> Unit,
    private val persistPending: () -> Unit,
    private val clearPending: () -> Unit,
) {
    fun <T> launch(startAndWait: () -> T): T {
        check(read() == previous) { "Launcher state changed before launch" }
        // Persistence must finish before the first write. A failed journal never enables anything.
        persistPending()
        try {
            check(read() == previous) { "Launcher state changed before enable" }
            write(temporary)
            check(read() == temporary) { "Launcher entry was not enabled" }
            return startAndWait()
        } finally {
            restore(previous, temporary, read, write)
            clearPending()
        }
    }

    companion object {
        /** Never overwrite a different override installed by another actor. Retain its recovery record. */
        fun restore(previous: Int, temporary: Int, read: () -> Int, write: (Int) -> Unit) {
            val current = read()
            check(current == previous || current == temporary) { "Launcher state changed externally; recovery retained" }
            if (current == temporary) write(previous)
            check(read() == previous) { "Launcher state could not be restored; recovery retained" }
        }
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
