package io.github.samolego.canta.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * 发送之后那一下动效：把图床上那 18 段视频里的对应一段，叠在这条消息上播一遍。
 *
 * 素材是**黑底光效**，所以播的时候要把黑色当透明（见 Android 那份 actual 里的 `BlackToAlpha`）
 * ——不这么做就是一块黑盖住聊天页。只做「播一遍」：10fps，播完就 [onFinished] 让调用方收掉
 * 自己；视频是按需从图床下的（见 `StickerFx`），下过的进 cacheDir。
 *
 * 桌面端与网页端没有这套实现，直接结束（回调立刻触发），消息保持静态。
 */
@Composable
expect fun StickerFxLayer(fxId: String, modifier: Modifier, onFinished: () -> Unit)
