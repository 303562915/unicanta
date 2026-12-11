package io.github.samolego.canta.ui.component

import androidx.compose.runtime.Composable

/**
 * Hosts the navigation surface behind a predictive-back gesture.
 *
 * On Android it takes the back event itself and drives a scale + slide transition from the
 * finger's progress, so the page follows the gesture instead of playing a fixed animation. On
 * desktop and web there is no back gesture, so it just draws [content] unchanged.
 */
@Composable
expect fun PredictiveBackHost(
    enabled: Boolean,
    onBack: () -> Unit,
    content: @Composable () -> Unit
)
