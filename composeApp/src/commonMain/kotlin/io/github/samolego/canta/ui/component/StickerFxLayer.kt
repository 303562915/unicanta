package io.github.samolego.canta.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * 发送之后那一下动效：把图床上那套透明 PNG 帧叠在这条消息上播一遍。
 *
 * 只做「播一遍」：10fps、播完就 [onFinished] 让调用方收掉自己；帧是按需从图床下的（见
 * `StickerFx`），下过的进 cacheDir。素材是**黑底抠成透明**的帧，所以没有黑方块、不需要播放器：
 * 播的时候只看得见光效本身，底下的表情和消息都还在。
 *
 * 桌面端与网页端没有这套素材的播放实现，直接结束（回调立刻触发），消息保持静态。
 */
@Composable
expect fun StickerFxLayer(fxId: String, modifier: Modifier, onFinished: () -> Unit)
