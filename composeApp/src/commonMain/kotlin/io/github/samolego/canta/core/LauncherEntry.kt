package io.github.samolego.canta.core

import androidx.compose.ui.graphics.ImageBitmap

/** One launcher activity exposed by the local package manager. */
data class LauncherEntry(
    val packageName: String,
    val appName: String,
    val componentName: String,
    val hidden: Boolean,
    val supported: Boolean,
    val icon: ImageBitmap? = null,
    /** Opening an ordinary disabled launcher requires the user's explicit choice to show it. */
    val requiresIconRestore: Boolean = false,
)
