package io.github.samolego.canta.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * 发送之后那一段动效：把图床上那 18 段视频里的对应一段**直接播出来**，盖住整个聊天界面。
 *
 * 不做抽帧、不做抠像、不铺遮罩——播的就是那一段 mp4 本身。素材是黑底光效，铺满整页之后
 * 四边留出的黑和视频自己的黑连成一片，看起来就是"整页暗下去、光在中间动"。只做「播一遍」：
 * 播完就 [onFinished] 让调用方收掉自己；视频按需从图床下（见 `StickerFx`），下过的进 cacheDir。
 *
 * 桌面端与网页端没有这套实现，直接结束（回调立刻触发），消息保持静态。
 */
@Composable
expect fun StickerFxLayer(fxId: String, modifier: Modifier, onFinished: () -> Unit)
