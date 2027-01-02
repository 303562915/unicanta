package io.github.samolego.canta.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier

/**
 * 桌面端与网页端没有这套动效：立刻结束，消息保持静态。
 *
 * 不做两端也播：要么再引一套图片解码 + 计时器（两端现在连聊天页都只是顺带跑），要么把 9MB
 * 素材塞进产物；动效是手机上的那点意思，这两端保持静态反而一致。
 */
@Composable
actual fun StickerFxLayer(fxId: String, modifier: Modifier, onFinished: () -> Unit) {
    LaunchedEffect(fxId) { onFinished() }
}
