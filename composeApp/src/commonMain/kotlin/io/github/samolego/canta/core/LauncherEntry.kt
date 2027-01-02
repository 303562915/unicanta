package io.github.samolego.canta.core

/** One launcher activity exposed by the local package manager. */
data class LauncherEntry(
    val packageName: String,
    val appName: String,
    val componentName: String,
    val hidden: Boolean,
    val supported: Boolean,
)
