package io.github.samolego.canta.ui.component

import androidx.compose.runtime.Composable

/** 桌面端与网页端不播动效，也就不需要预取。 */
@Composable
actual fun StickerFxPrefetch(fxIds: List<String>) = Unit
