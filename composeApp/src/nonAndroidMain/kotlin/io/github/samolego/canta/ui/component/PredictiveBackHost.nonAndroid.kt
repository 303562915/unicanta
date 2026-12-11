package io.github.samolego.canta.ui.component

import androidx.compose.runtime.Composable

@Composable
actual fun PredictiveBackHost(
    enabled: Boolean,
    onBack: () -> Unit,
    content: @Composable () -> Unit
) {
    content()
}
