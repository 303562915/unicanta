package io.github.samolego.canta.ui.component

import androidx.compose.runtime.Composable

/**
 * 发送一颗表情之后那一下动效：盖住聊天区的一层黑底，中间播一段几秒的 mp4。
 *
 * 只做「播一遍」这一件事：不循环、不带声音、播完就 [onFinished] 让调用方把自己收掉。
 * 视频按需从图床下（见 `StickerFx`），下过的进 cacheDir，同一段第二次发是本地读。
 *
 * 为什么是黑底而不是透明：交付的 18 段都是**烘焙在黑色背景上的光效**（yuv420p，没有 alpha，
 * 四角是纯黑）。叠在聊天页那种浅色背景上会多出一个黑方块；压成透明要走带 alpha 的编码，
 * Android 各家的解码器支持参差。铺一层黑底播，反而就是抖音私信里那一下——页面暗下去、
 * 动效亮起来。
 */
@Composable
expect fun StickerEffectOverlay(fxId: String, onFinished: () -> Unit)
