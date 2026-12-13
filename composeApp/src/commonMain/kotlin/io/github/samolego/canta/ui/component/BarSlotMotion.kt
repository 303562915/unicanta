package io.github.samolego.canta.ui.component

import androidx.compose.runtime.Composable

/** Calls [onShake] when the device is shaken. */
@Composable
internal expect fun BarSlotMotionEffect(onShake: () -> Unit)
