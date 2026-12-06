package io.github.samolego.canta.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect

/**
 * 桌面端与网页端没有这段动效：立刻结束，界面回到静态表情。
 *
 * 不做「桌面也播一下」的原因：桌面/网页要额外引一套播放器（VLC / HTML5 video），而这两个端
 * 现在连聊天页都只是顺带跑；动效是手机上的那点意思，两端保持静态反而一致。
 */
@Composable
actual fun StickerEffectOverlay(fxId: String, onFinished: () -> Unit) {
    LaunchedEffect(fxId) { onFinished() }
}
