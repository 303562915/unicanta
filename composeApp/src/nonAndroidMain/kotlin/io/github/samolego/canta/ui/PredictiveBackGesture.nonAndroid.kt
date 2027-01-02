package io.github.samolego.canta.ui

import androidx.compose.runtime.Composable

/** Predictive system-back gestures are Android-only; other targets retain their native navigation. */
@Suppress("UNUSED_PARAMETER")
@Composable
internal actual fun PredictiveBackGesture(
    enabled: Boolean,
    preview: BackPreview,
    canHandleBack: () -> Boolean,
    onPreviewStart: () -> Unit,
) = Unit
