package io.github.samolego.canta.ui.component

import androidx.compose.runtime.Composable

/**
 * 发送一颗表情之后那一下动效：聊天区轻轻压淡，中间一张深色圆角卡片里播一段几秒的 mp4。
 *
 * 只做「播一遍」这一件事：不循环、不带声音、播完就 [onFinished] 让调用方把自己收掉。
 * 视频按需从图床下（见 `StickerFx`），下过的进 cacheDir，同一段第二次发是本地读。
 *
 * 为什么是「压淡页面 + 深色卡片」而不是直接铺一层黑底：交付的 18 段都是**黑底光效**（yuv420p，
 * 没有 alpha，四角是纯黑），再叠一层不透明的黑等于把页面整个盖住；用户实测就是「发个表情
 * 整页全黑、看不到动效」。现在页面只压淡，动效在卡片里播，卡片底色与素材的补边同色，
 * 光效的四角和卡片相融，才真的看得见「在动」。
 */
@Composable
expect fun StickerEffectOverlay(fxId: String, onFinished: () -> Unit)
