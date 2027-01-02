package io.github.samolego.canta.ui.component

import androidx.compose.runtime.Composable

/**
 * 预热某几段动效：进聊天页时后台把"当前时段会用到的那几段"先下到本地。
 *
 * 只有 Android 侧有实现（[StickerFxLayer] 同样的图床来源）；桌面与网页端是空操作——
 * 那两端本来就不播动效。
 */
@Composable
expect fun StickerFxPrefetch(fxIds: List<String>)
