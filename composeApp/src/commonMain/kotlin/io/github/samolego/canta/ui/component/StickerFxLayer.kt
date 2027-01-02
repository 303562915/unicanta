package io.github.samolego.canta.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * 发送一颗「特效」表情之后那一下动效：把包内那一段**带动画的 WebP** 叠在消息上播一遍。
 *
 * WebP 动画自带透明——黑底在转码时就抠掉了，所以没有黑框、也不需要播放器或 GPU 处理，
 * 播出来的就是那段光效本身。只播一次，播完就 [onFinished] 让调用方收掉自己。
 *
 * 桌面端与网页端没有这套实现，直接结束（回调立刻触发），消息保持静态。
 */
@Composable
expect fun StickerFxLayer(fxId: String, modifier: Modifier, onFinished: () -> Unit)
